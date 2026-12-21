package com.deskpad.offline.core;

import com.deskpad.offline.model.Models;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Pure Java business logic engine for ChallanDesk.
 * Handles aggregation, search, A-Z grouping, FIFO payment allocation,
 * safe settlement with full 2-layer Undo (including paper checklist sync),
 * 24-hour Recovery Bin auto-purge, party rename/merge, duplicate serial warnings,
 * and Smart Merge / Replace All snapshot import.
 */
public final class LedgerEngine {
    private LedgerEngine() {}

    public static final String FILTER_ALL = "ALL";
    public static final String FILTER_CASH = Models.TYPE_CASH;
    public static final String FILTER_GST = Models.TYPE_GST;

    public static final int SORT_AZ = 0;
    public static final int SORT_HIGHEST = 1;

    public static final int BILL_SORT_NEWEST = 0;
    public static final int BILL_SORT_OLDEST = 1;
    public static final int BILL_SORT_SERIAL = 2;
    public static final int BILL_SORT_HIGHEST = 3;

    public static final int OVERDUE_DAYS = 30;

    public static List<Models.Bill> getActiveBills(Models.AppState state) {
        List<Models.Bill> out = new ArrayList<>();
        if (state == null || state.bills == null) return out;
        for (Models.Bill b : state.bills) {
            if (b != null && b.remaining() > 0.004) {
                out.add(b);
            }
        }
        return out;
    }

    public static Models.Summary computeSummary(List<Models.Bill> activeBills, String todayIso) {
        Models.Summary s = new Models.Summary();
        Map<String, Boolean> parties = new HashMap<>();
        for (Models.Bill b : activeBills) {
            double rem = b.remaining();
            if (rem <= 0.004) continue;
            s.billCount++;
            s.totalAll += rem;
            if (b.isGst()) s.totalGst += rem;
            else s.totalCash += rem;
            parties.put(FormatUtils.partyKeyOf(b.party, b.city), Boolean.TRUE);
            if (FormatUtils.ageDaysFrom(b.date, todayIso) >= OVERDUE_DAYS) {
                s.overdueCount++;
                s.overdueTotal += rem;
            }
        }
        s.partyCount = parties.size();
        return s;
    }

    public static List<Models.Bill> filterByType(List<Models.Bill> bills, String typeFilter) {
        if (typeFilter == null || FILTER_ALL.equals(typeFilter)) return new ArrayList<>(bills);
        List<Models.Bill> out = new ArrayList<>();
        for (Models.Bill b : bills) {
            if (FILTER_GST.equals(typeFilter) && b.isGst()) out.add(b);
            else if (FILTER_CASH.equals(typeFilter) && !b.isGst()) out.add(b);
        }
        return out;
    }

    public static List<Models.PartyGroup> groupParties(List<Models.Bill> bills, String todayIso) {
        Map<String, Models.PartyGroup> map = new LinkedHashMap<>();
        for (Models.Bill b : bills) {
            double rem = b.remaining();
            if (rem <= 0.004) continue;
            String key = FormatUtils.partyKeyOf(b.party, b.city);
            Models.PartyGroup g = map.get(key);
            if (g == null) {
                g = new Models.PartyGroup();
                g.key = key;
                g.party = FormatUtils.cleanText(b.party);
                g.city = FormatUtils.cleanText(b.city);
                map.put(key, g);
            }
            g.total += rem;
            if (b.isGst()) g.gstTotal += rem;
            else g.cashTotal += rem;
            if (b.paid > 0.004) g.hasPartial = true;
            int age = FormatUtils.ageDaysFrom(b.date, todayIso);
            if (age > g.oldestAgeDays) g.oldestAgeDays = age;
            if (age >= OVERDUE_DAYS) g.overdueCount++;
            g.bills.add(b);
        }
        return new ArrayList<>(map.values());
    }

    /** Active A-Z letters with party counts (sorted alphabetically, '#' last). */
    public static Map<String, Integer> computeLetterCounts(List<Models.PartyGroup> parties) {
        Map<String, Integer> counts = new TreeMap<>(new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                if ("#".equals(a) && !"#".equals(b)) return 1;
                if ("#".equals(b) && !"#".equals(a)) return -1;
                return a.compareTo(b);
            }
        });
        for (Models.PartyGroup p : parties) {
            String bucket = FormatUtils.firstLetterBucket(p.party);
            Integer prev = counts.get(bucket);
            counts.put(bucket, prev == null ? 1 : prev + 1);
        }
        return counts;
    }

    public static List<Models.PartyGroup> filterAndSortParties(
            List<Models.PartyGroup> parties,
            String letterFilter,
            String query,
            boolean overdueOnly,
            int sortMode
    ) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<Models.PartyGroup> out = new ArrayList<>();
        for (Models.PartyGroup p : parties) {
            if (overdueOnly && p.oldestAgeDays < OVERDUE_DAYS) continue;
            if (letterFilter != null && !FILTER_ALL.equals(letterFilter)) {
                if (!FormatUtils.firstLetterBucket(p.party).equals(letterFilter)) continue;
            }
            if (!q.isEmpty()) {
                boolean match = p.party.toLowerCase(Locale.ROOT).contains(q)
                        || p.city.toLowerCase(Locale.ROOT).contains(q);
                if (!match) {
                    for (Models.Bill b : p.bills) {
                        if (b.challanNo != null && b.challanNo.toLowerCase(Locale.ROOT).contains(q)) {
                            match = true;
                            break;
                        }
                    }
                }
                if (!match) continue;
            }
            out.add(p);
        }

        Collections.sort(out, new Comparator<Models.PartyGroup>() {
            @Override
            public int compare(Models.PartyGroup a, Models.PartyGroup b) {
                if (sortMode == SORT_HIGHEST) {
                    int c = Double.compare(b.total, a.total);
                    if (c != 0) return c;
                }
                int c = a.party.compareToIgnoreCase(b.party);
                if (c != 0) return c;
                return a.city.compareToIgnoreCase(b.city);
            }
        });
        return out;
    }

    public static List<Models.Bill> filterAndSortBills(
            List<Models.Bill> bills,
            String letterFilter,
            String query,
            boolean overdueOnly,
            String todayIso,
            int billSortMode
    ) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<Models.Bill> out = new ArrayList<>();
        for (Models.Bill b : bills) {
            if (b.remaining() <= 0.004) continue;
            if (overdueOnly && FormatUtils.ageDaysFrom(b.date, todayIso) < OVERDUE_DAYS) continue;
            if (letterFilter != null && !FILTER_ALL.equals(letterFilter)) {
                if (!FormatUtils.firstLetterBucket(b.party).equals(letterFilter)) continue;
            }
            if (!q.isEmpty()) {
                boolean match = (b.party != null && b.party.toLowerCase(Locale.ROOT).contains(q))
                        || (b.city != null && b.city.toLowerCase(Locale.ROOT).contains(q))
                        || (b.challanNo != null && b.challanNo.toLowerCase(Locale.ROOT).contains(q))
                        || (b.note != null && b.note.toLowerCase(Locale.ROOT).contains(q));
                if (!match) continue;
            }
            out.add(b);
        }

        Collections.sort(out, new Comparator<Models.Bill>() {
            @Override
            public int compare(Models.Bill a, Models.Bill b) {
                switch (billSortMode) {
                    case BILL_SORT_OLDEST: {
                        int d = safeStr(a.date).compareTo(safeStr(b.date));
                        if (d != 0) return d;
                        return Long.compare(a.createdAt, b.createdAt);
                    }
                    case BILL_SORT_SERIAL: {
                        int s = FormatUtils.compareChallanNo(a.challanNo, b.challanNo);
                        if (s != 0) return s;
                        return safeStr(a.date).compareTo(safeStr(b.date));
                    }
                    case BILL_SORT_HIGHEST: {
                        int r = Double.compare(b.remaining(), a.remaining());
                        if (r != 0) return r;
                        return safeStr(b.date).compareTo(safeStr(a.date));
                    }
                    case BILL_SORT_NEWEST:
                    default: {
                        int d = safeStr(b.date).compareTo(safeStr(a.date));
                        if (d != 0) return d;
                        return Long.compare(b.createdAt, a.createdAt);
                    }
                }
            }
        });
        return out;
    }

    public static List<Models.Bill> getPartyBillsFifo(Models.AppState state, String partyKey, String scopeType) {
        List<Models.Bill> out = new ArrayList<>();
        for (Models.Bill b : getActiveBills(state)) {
            if (!FormatUtils.partyKeyOf(b.party, b.city).equals(partyKey)) continue;
            if (scopeType != null) {
                if (FILTER_GST.equals(scopeType) && !b.isGst()) continue;
                if (FILTER_CASH.equals(scopeType) && b.isGst()) continue;
            }
            out.add(b);
        }
        sortFifo(out);
        return out;
    }

    public static void sortFifo(List<Models.Bill> bills) {
        Collections.sort(bills, new Comparator<Models.Bill>() {
            @Override
            public int compare(Models.Bill a, Models.Bill b) {
                int d = safeStr(a.date).compareTo(safeStr(b.date));
                if (d != 0) return d;
                int c = Long.compare(a.createdAt, b.createdAt);
                if (c != 0) return c;
                return FormatUtils.compareChallanNo(a.challanNo, b.challanNo);
            }
        });
    }

    public static Models.AllocationPreview previewAllocation(List<Models.Bill> targets, double amount) {
        Models.AllocationPreview preview = new Models.AllocationPreview();
        preview.amountEntered = amount > 0 ? amount : 0.0;
        double pending = 0.0;
        for (Models.Bill b : targets) pending += b.remaining();
        preview.totalPending = pending;

        if (amount <= 0.004 || targets.isEmpty()) return preview;

        double left = amount;
        for (Models.Bill b : targets) {
            if (left <= 0.004) break;
            double rem = b.remaining();
            if (rem <= 0.004) continue;
            double applied = Math.min(rem, left);
            left -= applied;
            double newRem = Math.max(0.0, rem - applied);
            boolean cleared = newRem <= 0.004;

            Models.AllocationLine line = new Models.AllocationLine();
            line.bill = b;
            line.beforeRemaining = rem;
            line.applied = applied;
            line.afterRemaining = cleared ? 0.0 : newRem;
            line.willClear = cleared;
            preview.lines.add(line);
            if (cleared) preview.clearedCount++;
        }
        preview.excess = left > 0.004 ? left : 0.0;
        return preview;
    }

    public static Models.UndoSnapshot settleSingleBill(
            Models.AppState state,
            String billId,
            boolean addToPaperQueue,
            long nowMs
    ) {
        Models.Bill target = findBill(state, billId);
        if (target == null) return null;

        Models.UndoSnapshot undo = captureUndo(state, "Challan #" + target.challanNo + " settled & wiped");
        moveBillToBin(state, target, addToPaperQueue, nowMs);
        return undo;
    }

    /**
     * Removes a mistaken/duplicate challan to the 24h Recovery Bin WITHOUT marking it paid
     * and WITHOUT adding it to the Paper Tear-Off Checklist.
     */
    public static Models.UndoSnapshot voidBill(Models.AppState state, String billId, long nowMs) {
        Models.Bill target = findBill(state, billId);
        if (target == null) return null;
        Models.UndoSnapshot undo = captureUndo(state, "Removed Challan #" + target.challanNo + " (in 24h bin)");
        double prevPaid = target.paid;
        target.updatedAt = nowMs;
        moveBillToBinInternal(state, target, prevPaid, false, nowMs);
        return undo;
    }

    /**
     * Applies partial or lump-sum FIFO payment against target bills.
     * Rejects amount <= 0 or amount exceeding total pending in scope.
     */
    public static Models.UndoSnapshot applyPayment(
            Models.AppState state,
            List<Models.Bill> orderedTargets,
            double amount,
            boolean addToPaperQueue,
            long nowMs
    ) {
        if (orderedTargets == null || orderedTargets.isEmpty()) return null;
        Models.AllocationPreview preview = previewAllocation(orderedTargets, amount);
        if (amount <= 0.004 || preview.excess > 0.004 || preview.lines.isEmpty()) {
            return null;
        }

        int cleared = 0;
        String msgPreview = preview.clearedCount > 0
                ? "Settled & wiped " + preview.clearedCount + (preview.clearedCount == 1 ? " bill" : " bills")
                : "Part payment recorded (" + FormatUtils.formatINR(amount) + ")";
        Models.UndoSnapshot undo = captureUndo(state, msgPreview);

        double left = amount;
        for (Models.Bill targetRef : orderedTargets) {
            if (left <= 0.004) break;
            Models.Bill live = findBill(state, targetRef.id);
            if (live == null) continue;
            double rem = live.remaining();
            if (rem <= 0.004) continue;
            double prevPaid = live.paid;
            double applied = Math.min(rem, left);
            left -= applied;
            live.paid = prevPaid + applied;
            live.updatedAt = nowMs;
            if (live.remaining() <= 0.004) {
                live.paid = live.amount;
                moveBillToBinInternal(state, live, prevPaid, addToPaperQueue, nowMs);
                cleared++;
            }
        }
        undo.message = cleared > 0
                ? "Settled & wiped " + cleared + (cleared == 1 ? " bill" : " bills")
                : "Part payment recorded (" + FormatUtils.formatINR(amount) + ")";
        return undo;
    }

    private static void moveBillToBin(Models.AppState state, Models.Bill bill, boolean addToPaperQueue, long nowMs) {
        double prevPaid = bill.paid;
        bill.paid = bill.amount;
        bill.updatedAt = nowMs;
        moveBillToBinInternal(state, bill, prevPaid, addToPaperQueue, nowMs);
    }

    private static void moveBillToBinInternal(
            Models.AppState state,
            Models.Bill bill,
            double prevPaid,
            boolean addToPaperQueue,
            long nowMs
    ) {
        state.bills.remove(bill);
        String pqId = null;
        if (addToPaperQueue) {
            pqId = FormatUtils.safeId("pq");
            Models.PaperQueueItem pq = new Models.PaperQueueItem();
            pq.id = pqId;
            pq.billId = bill.id;
            pq.challanNo = bill.challanNo;
            pq.party = bill.party;
            pq.city = bill.city;
            pq.type = bill.type;
            pq.amount = bill.amount;
            pq.settledAt = nowMs;
            state.paperQueue.add(0, pq);
        }
        Models.BinEntry entry = new Models.BinEntry();
        entry.bill = bill.copy();
        entry.deletedAt = nowMs;
        // Safety: if somehow prevPaid >= amount, reset to 0 on restore so bill is active again.
        entry.prevPaid = (prevPaid >= 0 && prevPaid < bill.amount - 0.004) ? prevPaid : 0.0;
        entry.paperQueueId = pqId;
        state.bin.add(0, entry);
    }

    public static Models.UndoSnapshot captureUndo(Models.AppState state, String message) {
        Models.UndoSnapshot u = new Models.UndoSnapshot();
        u.bills = state.copyBills();
        u.bin = state.copyBin();
        u.paperQueue = state.copyPaperQueue();
        u.message = message;
        return u;
    }

    public static void restoreUndo(Models.AppState state, Models.UndoSnapshot undo) {
        if (undo == null) return;
        state.bills = undo.bills;
        state.bin = undo.bin;
        state.paperQueue = undo.paperQueue;
    }

    /**
     * Restores a bill from the 24h Recovery Bin with its exact pre-settlement paid amount
     * (fixes the prototype's ₹1 remaining bug) and removes its linked Paper Tear-Off item.
     */
    public static Models.Bill restoreFromBin(Models.AppState state, String billId, long nowMs) {
        Models.BinEntry found = null;
        for (Models.BinEntry e : state.bin) {
            if (e.bill != null && e.bill.id.equals(billId)) {
                found = e;
                break;
            }
        }
        if (found == null) return null;

        state.bin.remove(found);
        Models.Bill restored = found.bill.copy();
        double targetPaid = (found.prevPaid >= 0 && found.prevPaid < restored.amount - 0.004)
                ? found.prevPaid
                : 0.0;
        restored.paid = targetPaid;
        restored.updatedAt = nowMs;

        // Avoid duplicate ID if somehow imported again while in bin
        removeBillById(state, restored.id);
        state.bills.add(0, restored);

        if (found.paperQueueId != null && !found.paperQueueId.isEmpty()) {
            for (int i = state.paperQueue.size() - 1; i >= 0; i--) {
                if (found.paperQueueId.equals(state.paperQueue.get(i).id)) {
                    state.paperQueue.remove(i);
                }
            }
        }
        return restored;
    }

    /** Permanently removes one entry from the 24h Recovery Bin (e.g., once paper slip is torn). */
    public static String removeFromBin(Models.AppState state, String billId) {
        if (state == null || state.bin == null || billId == null) return null;
        for (int i = 0; i < state.bin.size(); i++) {
            Models.BinEntry e = state.bin.get(i);
            if (e != null && e.bill != null && billId.equals(e.bill.id)) {
                String photo = e.bill.photoFile;
                state.bin.remove(i);
                if (e.paperQueueId != null && !e.paperQueueId.isEmpty() && state.paperQueue != null) {
                    for (int j = state.paperQueue.size() - 1; j >= 0; j--) {
                        if (e.paperQueueId.equals(state.paperQueue.get(j).id)) {
                            state.paperQueue.remove(j);
                        }
                    }
                }
                return photo;
            }
        }
        return null;
    }

    /** Purges entries older than 24h and returns photo filenames safe to delete from disk. */
    public static List<String> purgeExpiredBin(Models.AppState state, long nowMs) {
        List<String> orphanedPhotos = new ArrayList<>();
        if (state == null || state.bin == null) return orphanedPhotos;
        for (int i = state.bin.size() - 1; i >= 0; i--) {
            Models.BinEntry e = state.bin.get(i);
            if (e == null || e.bill == null || (nowMs - e.deletedAt) >= Models.BIN_TTL_MS) {
                if (e != null && e.bill != null && e.bill.photoFile != null && !e.bill.photoFile.isEmpty()) {
                    orphanedPhotos.add(e.bill.photoFile);
                }
                state.bin.remove(i);
            }
        }
        return orphanedPhotos;
    }

    public static void rememberSerial(Models.AppState state, Models.Bill b) {
        if (state == null || b == null || b.challanNo == null) return;
        FormatUtils.ParsedSerial ps = FormatUtils.parseSerial(b.challanNo);
        if (ps == null) return;

        FormatUtils.ParsedSerial curAll = FormatUtils.parseSerial(state.lastChallanNo);
        if (curAll == null || ps.number > curAll.number) {
            state.lastChallanNo = b.challanNo.trim();
        }
        if (b.isGst()) {
            FormatUtils.ParsedSerial curGst = FormatUtils.parseSerial(state.lastGstSerial);
            if (curGst == null || ps.number > curGst.number) {
                state.lastGstSerial = b.challanNo.trim();
            }
        } else {
            FormatUtils.ParsedSerial curCash = FormatUtils.parseSerial(state.lastCashSerial);
            if (curCash == null || ps.number > curCash.number) {
                state.lastCashSerial = b.challanNo.trim();
            }
        }
    }

    public static int renameParty(Models.AppState state, String oldKey, String newParty, String newCity, long nowMs) {
        String p = FormatUtils.cleanText(newParty);
        String c = FormatUtils.cleanText(newCity);
        if (p.isEmpty()) return 0;
        int count = 0;
        for (Models.Bill b : state.bills) {
            if (FormatUtils.partyKeyOf(b.party, b.city).equals(oldKey)) {
                b.party = p;
                b.city = c;
                b.updatedAt = nowMs;
                count++;
            }
        }
        return count;
    }

    public static Models.Bill findDuplicateChallan(Models.AppState state, String challanNo, String type, String excludeId) {
        String norm = FormatUtils.cleanText(challanNo).toLowerCase(Locale.ROOT);
        if (norm.isEmpty()) return null;
        String targetType = Models.TYPE_GST.equalsIgnoreCase(type) ? Models.TYPE_GST : Models.TYPE_CASH;
        for (Models.Bill b : getActiveBills(state)) {
            if (excludeId != null && excludeId.equals(b.id)) continue;
            String bType = b.isGst() ? Models.TYPE_GST : Models.TYPE_CASH;
            if (bType.equals(targetType) && FormatUtils.cleanText(b.challanNo).toLowerCase(Locale.ROOT).equals(norm)) {
                return b;
            }
        }
        return null;
    }

    public static List<Models.PaperQueueItem> getSortedPaperQueue(Models.AppState state) {
        List<Models.PaperQueueItem> copy = state.copyPaperQueue();
        Collections.sort(copy, new Comparator<Models.PaperQueueItem>() {
            @Override
            public int compare(Models.PaperQueueItem a, Models.PaperQueueItem b) {
                int s = FormatUtils.compareChallanNo(a.challanNo, b.challanNo);
                if (s != 0) return s;
                return Long.compare(a.settledAt, b.settledAt);
            }
        });
        return copy;
    }

    public static Models.MergeStats mergeImportedBills(
            Models.AppState state,
            List<Models.Bill> incoming,
            boolean replaceAll,
            long nowMs
    ) {
        Models.MergeStats stats = new Models.MergeStats();
        List<Models.Bill> valid = new ArrayList<>();
        for (Models.Bill raw : incoming) {
            Models.Bill clean = sanitizeImportedBill(raw, nowMs);
            if (clean == null) {
                stats.skippedInvalid++;
                continue;
            }
            valid.add(clean);
        }

        if (replaceAll) {
            state.bills = valid;
            state.isDemo = false;
            stats.added = valid.size();
            for (Models.Bill b : valid) rememberSerial(state, b);
            return stats;
        }

        Map<String, Models.Bill> map = new LinkedHashMap<>();
        for (Models.Bill b : state.bills) {
            map.put(b.id, b);
        }
        for (Models.Bill inc : valid) {
            Models.Bill existing = map.get(inc.id);
            if (existing == null) {
                map.put(inc.id, inc);
                stats.added++;
                rememberSerial(state, inc);
            } else {
                long incTs = inc.updatedAt > 0 ? inc.updatedAt : inc.createdAt;
                long exTs = existing.updatedAt > 0 ? existing.updatedAt : existing.createdAt;
                if (incTs > exTs || (incTs == exTs && inc.paid > existing.paid + 0.004)) {
                    map.put(inc.id, inc);
                    stats.updated++;
                    rememberSerial(state, inc);
                } else {
                    stats.keptLocal++;
                }
            }
        }
        state.bills = new ArrayList<>(map.values());
        state.isDemo = false;
        return stats;
    }

    private static Models.Bill sanitizeImportedBill(Models.Bill raw, long nowMs) {
        if (raw == null) return null;
        String party = FormatUtils.cleanText(raw.party);
        String challanNo = FormatUtils.cleanText(raw.challanNo);
        if (party.isEmpty() || challanNo.isEmpty()) return null;
        if (Double.isNaN(raw.amount) || Double.isInfinite(raw.amount) || raw.amount <= 0.0) return null;

        Models.Bill b = raw.copy();
        b.id = (b.id == null || b.id.trim().isEmpty()) ? FormatUtils.safeId("b") : b.id.trim();
        b.party = party;
        b.city = FormatUtils.cleanText(b.city);
        b.challanNo = challanNo;
        b.type = Models.TYPE_GST.equalsIgnoreCase(b.type) ? Models.TYPE_GST : Models.TYPE_CASH;
        b.note = FormatUtils.cleanText(b.note);
        if (b.date == null || FormatUtils.isoToEpochDay(b.date) == Long.MIN_VALUE) {
            b.date = FormatUtils.todayLocalIso();
        }
        if (Double.isNaN(b.paid) || Double.isInfinite(b.paid) || b.paid < 0.0) b.paid = 0.0;
        if (b.paid > b.amount) b.paid = b.amount;
        if (b.createdAt <= 0L) b.createdAt = nowMs;
        if (b.updatedAt <= 0L) b.updatedAt = b.createdAt;
        b.photoRotation = ((b.photoRotation % 360) + 360) % 360;
        if (b.photoRotation % 90 != 0) b.photoRotation = 0;
        return b;
    }

    public static Models.Bill findBill(Models.AppState state, String billId) {
        if (state == null || billId == null) return null;
        for (Models.Bill b : state.bills) {
            if (b != null && billId.equals(b.id)) return b;
        }
        return null;
    }

    private static void removeBillById(Models.AppState state, String billId) {
        for (int i = state.bills.size() - 1; i >= 0; i--) {
            if (billId.equals(state.bills.get(i).id)) state.bills.remove(i);
        }
    }

    private static String safeStr(String s) {
        return s == null ? "" : s;
    }
}
