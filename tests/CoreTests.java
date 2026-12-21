import com.deskpad.offline.core.FormatUtils;
import com.deskpad.offline.core.LedgerEngine;
import com.deskpad.offline.core.MiniJson;
import com.deskpad.offline.core.PinSecurity;
import com.deskpad.offline.core.SnapshotCodec;
import com.deskpad.offline.model.Models;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Comprehensive JVM unit test suite verifying every core rule and every fixed prototype bug.
 */
public final class CoreTests {
    private static int passed = 0;
    private static int failed = 0;

    private static void assertEq(String name, Object expected, Object actual) {
        if (expected == null ? actual == null : expected.equals(actual)) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL [" + name + "]: expected=<" + expected + "> actual=<" + actual + ">");
        }
    }

    private static void assertTrue(String name, boolean cond) {
        if (cond) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL [" + name + "]: expected true");
        }
    }

    private static Models.Bill bill(String id, String party, String city, String no, String date,
                                    double amt, double paid, String type, long ts) {
        Models.Bill b = new Models.Bill();
        b.id = id; b.party = party; b.city = city; b.challanNo = no; b.date = date;
        b.amount = amt; b.paid = paid; b.type = type; b.note = "test note";
        b.createdAt = ts; b.updatedAt = ts;
        return b;
    }

    public static void main(String[] args) {
        // 1. INR Formatting
        assertEq("INR 0", "₹0", FormatUtils.formatINR(0));
        assertEq("INR 999", "₹999", FormatUtils.formatINR(999));
        assertEq("INR 1000", "₹1,000", FormatUtils.formatINR(1000));
        assertEq("INR 11300", "₹11,300", FormatUtils.formatINR(11300));
        assertEq("INR 182885", "₹1,82,885", FormatUtils.formatINR(182885));
        assertEq("INR 1234567", "₹12,34,567", FormatUtils.formatINR(1234567));
        assertEq("INR 12345678", "₹1,23,45,678", FormatUtils.formatINR(12345678));
        assertEq("INR paise", "₹1,250.50", FormatUtils.formatINR(1250.5));
        assertEq("INR neg", "-₹1,000", FormatUtils.formatINR(-1000));
        assertEq("INR NaN", "₹0", FormatUtils.formatINR(Double.NaN));

        // 2. Date & Aging (DST/UTC safe!)
        assertEq("age same day", 0, FormatUtils.ageDaysFrom("2026-12-19", "2026-12-19"));
        assertEq("age 32d", 32, FormatUtils.ageDaysFrom("2026-11-17", "2026-12-19"));
        assertEq("age future clamps 0", 0, FormatUtils.ageDaysFrom("2026-12-25", "2026-12-19"));
        assertEq("age invalid 0", 0, FormatUtils.ageDaysFrom("bad-date", "2026-12-19"));
        assertEq("date short", "10 Dec 26", FormatUtils.formatDateShort("2026-12-10"));
        assertEq("date short 5", "5 Nov 26", FormatUtils.formatDateShort("2026-11-05"));

        // 3. Serial number suggestion (preserving padding, prefix, and remembered max!)
        List<Models.Bill> serialBills = new ArrayList<>();
        serialBills.add(bill("1", "A", "X", "005", "2026-12-01", 100, 0, "CASH", 1));
        assertEq("next padded", "006", FormatUtils.suggestNextChallanNo(serialBills, "CASH", "", "", ""));
        serialBills.add(bill("2", "B", "Y", "515", "2026-12-02", 100, 0, "CASH", 2));
        assertEq("next plain", "516", FormatUtils.suggestNextChallanNo(serialBills, "CASH", "", "", ""));
        serialBills.add(bill("3", "C", "Z", "G-204", "2026-12-03", 100, 0, "GST", 3));
        assertEq("next GST prefix", "G-205", FormatUtils.suggestNextChallanNo(serialBills, "GST", "", "", ""));
        // Remembered serial prevents rewind after settling #550
        assertEq("next remembered", "551", FormatUtils.suggestNextChallanNo(serialBills, "CASH", "550", "550", ""));

        // 4. Natural Challan # comparison
        assertTrue("cmp 32 < 515", FormatUtils.compareChallanNo("32", "515") < 0);
        assertTrue("cmp 005 < 32", FormatUtils.compareChallanNo("005", "32") < 0);
        assertTrue("cmp G-204 == G-204", FormatUtils.compareChallanNo("G-204", "G-204") == 0);

        // 5. Party Grouping (same name, different city stays separate!)
        Models.AppState st = new Models.AppState();
        st.bills.add(bill("b1", "Akif Traders", "Panvel", "101", "2026-11-10", 10000, 0, "CASH", 100));
        st.bills.add(bill("b2", "Akif Traders", "Panvel", "102", "2026-12-10", 20000, 5000, "GST", 200));
        st.bills.add(bill("b3", "Akif Traders", "Surat", "103", "2026-12-12", 5000, 0, "CASH", 300));
        st.bills.add(bill("b4", "Patel Agency", "Rajkot", "104", "2026-11-01", 8000, 0, "GST", 400));

        Models.Summary sum = LedgerEngine.computeSummary(LedgerEngine.getActiveBills(st), "2026-12-19");
        assertEq("sum parties", 3, sum.partyCount);
        assertEq("sum bills", 4, sum.billCount);
        assertEq("sum cash", 15000.0, sum.totalCash);
        assertEq("sum gst", 23000.0, sum.totalGst);
        assertEq("sum all", 38000.0, sum.totalAll);
        assertEq("sum overdue count", 2, sum.overdueCount);

        List<Models.PartyGroup> groups = LedgerEngine.groupParties(st.bills, "2026-12-19");
        Map<String, Integer> letters = LedgerEngine.computeLetterCounts(groups);
        assertEq("letter A count", Integer.valueOf(2), letters.get("A"));
        assertEq("letter P count", Integer.valueOf(1), letters.get("P"));

        // Search by challan #, city, name
        assertEq("search challan", 1, LedgerEngine.filterAndSortParties(groups, "ALL", "103", false, 0).size());
        assertEq("search city", 1, LedgerEngine.filterAndSortParties(groups, "ALL", "panvel", false, 0).size());
        assertEq("filter overdue", 2, LedgerEngine.filterAndSortParties(groups, "ALL", "", true, 0).size());

        // 6. FIFO Partial Payment + Excess Rejection + Full Undo (incl. paperQueue!)
        Models.AppState paySt = new Models.AppState();
        paySt.bills.add(bill("p1", "Azam", "Jaipur", "10", "2026-11-01", 10000, 2000, "CASH", 1)); // rem 8000
        paySt.bills.add(bill("p2", "Azam", "Jaipur", "20", "2026-12-01", 12000, 0, "CASH", 2));    // rem 12000
        paySt.bills.add(bill("p3", "Azam", "Jaipur", "G-1", "2026-12-05", 5000, 0, "GST", 3));

        List<Models.Bill> fifoCash = LedgerEngine.getPartyBillsFifo(paySt, FormatUtils.partyKeyOf("Azam", "Jaipur"), "CASH");
        assertEq("fifo count", 2, fifoCash.size());
        assertEq("fifo oldest first", "p1", fifoCash.get(0).id);

        // Excess payment must be rejected cleanly!
        assertEq("reject excess", null, LedgerEngine.applyPayment(paySt, fifoCash, 25000, true, 1000L));
        assertEq("bills unchanged after excess", 3, paySt.bills.size());

        // Pay 11,000 -> clears p1 (8,000 rem) and leaves p2 at 9,000 rem (3,000 paid)!
        Models.UndoSnapshot undoPay = LedgerEngine.applyPayment(paySt, fifoCash, 11000, true, 2000L);
        assertTrue("payment succeeded", undoPay != null);
        assertEq("active after pay", 2, paySt.bills.size());
        assertEq("bin after pay", 1, paySt.bin.size());
        assertEq("paperQueue after pay", 1, paySt.paperQueue.size());
        assertEq("p2 rem", 9000.0, LedgerEngine.findBill(paySt, "p2").remaining());

        // Recovery Bin Restore must restore p1 with EXACT prevPaid=2000 (NOT ₹1 balance bug!)
        Models.Bill restored = LedgerEngine.restoreFromBin(paySt, "p1", 3000L);
        assertTrue("restored p1", restored != null);
        assertEq("restored p1 paid", 2000.0, restored.paid);
        assertEq("restored p1 rem", 8000.0, restored.remaining());
        assertEq("paperQueue cleared on restore", 0, paySt.paperQueue.size());
        assertEq("bin empty on restore", 0, paySt.bin.size());

        // Now test full UndoSnapshot after payment (restores bills + bin + paperQueue together!)
        LedgerEngine.restoreUndo(paySt, undoPay);
        assertEq("undo bills count", 3, paySt.bills.size());
        assertEq("undo bin empty", 0, paySt.bin.size());
        assertEq("undo paperQueue empty", 0, paySt.paperQueue.size());
        assertEq("undo p1 rem", 8000.0, LedgerEngine.findBill(paySt, "p1").remaining());
        assertEq("undo p2 rem", 12000.0, LedgerEngine.findBill(paySt, "p2").remaining());

        // 7. Single-bill settle + Undo + 24h auto-purge returns orphaned photo filename
        Models.Bill withPhoto = bill("ph1", "Ezzy", "Padra", "851", "2026-12-10", 5000, 0, "CASH", 5);
        withPhoto.photoFile = "demo_851.jpg";
        paySt.bills.add(withPhoto);
        Models.UndoSnapshot undoSettle = LedgerEngine.settleSingleBill(paySt, "ph1", true, 10_000L);
        assertTrue("settle ok", undoSettle != null);
        assertEq("settled in bin", 1, paySt.bin.size());
        assertEq("settled in pq", 1, paySt.paperQueue.size());
        List<String> notExpired = LedgerEngine.purgeExpiredBin(paySt, 10_000L + Models.BIN_TTL_MS - 1000L);
        assertEq("not expired yet", 0, notExpired.size());
        List<String> expired = LedgerEngine.purgeExpiredBin(paySt, 10_000L + Models.BIN_TTL_MS + 1000L);
        assertEq("expired photo returned", 1, expired.size());
        assertEq("expired filename", "demo_851.jpg", expired.get(0));
        assertEq("bin purged", 0, paySt.bin.size());

        // Undo restores bill & removes pq item!
        LedgerEngine.restoreUndo(paySt, undoSettle);
        assertEq("undo settle bill back", true, LedgerEngine.findBill(paySt, "ph1") != null);
        assertEq("undo settle pq gone", 0, paySt.paperQueue.size());

        // 8. Party rename & duplicate merge
        Models.AppState renSt = new Models.AppState();
        renSt.bills.add(bill("r1", "Akif Trd", "Panvel", "1", "2026-12-01", 100, 0, "CASH", 1));
        renSt.bills.add(bill("r2", "Akif Traders", "Panvel", "2", "2026-12-02", 200, 0, "CASH", 2));
        LedgerEngine.renameParty(renSt, FormatUtils.partyKeyOf("Akif Trd", "Panvel"), "Akif Traders", "Panvel", 99L);
        assertEq("merged into 1 party", 1, LedgerEngine.groupParties(renSt.bills, "2026-12-19").size());

        // 9. Duplicate challan check (Cash vs GST separate books!)
        assertTrue("dup cash", LedgerEngine.findDuplicateChallan(renSt, "1", "CASH", null) != null);
        assertTrue("no dup exclude self", LedgerEngine.findDuplicateChallan(renSt, "1", "CASH", "r1") == null);
        assertTrue("gst book separate", LedgerEngine.findDuplicateChallan(renSt, "1", "GST", null) == null);

        // 10. PIN Security (salted SHA-256)
        assertTrue("valid 0042", PinSecurity.isValidPin("0042"));
        assertTrue("invalid 123", !PinSecurity.isValidPin("123"));
        assertTrue("invalid abcd", !PinSecurity.isValidPin("abcd"));
        String salt = PinSecurity.generateSalt();
        String hash = PinSecurity.hashPin("4829", salt);
        assertTrue("hash not plaintext", !hash.contains("4829"));
        assertTrue("verify correct", PinSecurity.verifyPin("4829", hash, salt));
        assertTrue("verify wrong", !PinSecurity.verifyPin("4828", hash, salt));

        // 11. MiniJson & SnapshotCodec roundtrip (Unicode ₹, Hindi/Gujarati, quotes, newlines!)
        Models.AppState jsonSt = new Models.AppState();
        jsonSt.pinSalt = salt;
        jsonSt.pinHash = hash;
        jsonSt.autoLock = true;
        jsonSt.flagSecure = true;
        Models.Bill ub = bill("u1", "श्री गणेश ट्रेडर्स \"VIP\"", "राजकोट\nGujarat", "G-99", "2026-12-15", 182885.5, 5000, "GST", 1000L);
        ub.note = "₹5000 advance\tcheque";
        ub.photoFile = "test.jpg";
        jsonSt.bills.add(ub);

        String stateJson = SnapshotCodec.encodeState(jsonSt);
        Models.AppState decoded = SnapshotCodec.decodeState(stateJson);
        assertEq("state party roundtrip", ub.party, decoded.bills.get(0).party);
        assertEq("state city roundtrip", ub.city, decoded.bills.get(0).city);
        assertEq("state amount roundtrip", 182885.5, decoded.bills.get(0).amount);
        assertEq("state note roundtrip", ub.note, decoded.bills.get(0).note);
        assertEq("state flagSecure roundtrip", true, decoded.flagSecure);
        assertTrue("state pin still works", PinSecurity.verifyPin("4829", decoded.pinHash, decoded.pinSalt));

        // Portable snapshot roundtrip + safe URI check
        final Map<String, String> mockPhotos = new HashMap<>();
        mockPhotos.put("test.jpg", "data:image/jpeg;base64,/9j/4AAQ");
        SnapshotCodec.PhotoBridge bridge = new SnapshotCodec.PhotoBridge() {
            @Override public String readPhotoAsDataUri(String f) { return mockPhotos.get(f); }
            @Override public String saveDataUriAsPhoto(String uri, String id) { return "imp_" + id + ".jpg"; }
        };
        String snapJson = SnapshotCodec.encodeSnapshot(jsonSt, 5000L, bridge);
        SnapshotCodec.ParsedSnapshot ps = SnapshotCodec.decodeSnapshot(snapJson, bridge);
        assertEq("snap bills", 1, ps.bills.size());
        assertEq("snap photos", 1, ps.photoCount);
        assertEq("snap imported file", "imp_u1.jpg", ps.bills.get(0).photoFile);
        assertTrue("reject js uri", !SnapshotCodec.isSafeImageDataUri("javascript:alert(1)"));
        assertTrue("allow jpeg uri", SnapshotCodec.isSafeImageDataUri("data:image/jpeg;base64,abc"));

        // 12. Smart Merge respects newer updatedAt and skips invalid rows
        Models.AppState mSt = new Models.AppState();
        mSt.bills.add(bill("m1", "Alpha", "City", "1", "2026-12-01", 1000, 0, "CASH", 5000L)); // newer local
        mSt.bills.add(bill("m2", "Beta", "City", "2", "2026-12-01", 2000, 0, "CASH", 1000L));  // older local
        List<Models.Bill> inc = new ArrayList<>();
        inc.add(bill("m1", "Alpha Old", "City", "1", "2026-12-01", 1000, 0, "CASH", 2000L));   // older incoming -> keep local
        inc.add(bill("m2", "Beta New", "City", "2", "2026-12-01", 2500, 500, "CASH", 9000L));  // newer incoming -> update
        inc.add(bill("m3", "Gamma", "City", "3", "2026-12-02", 3000, 0, "GST", 3000L));        // new -> add
        inc.add(bill("bad", "Zero", "City", "4", "2026-12-02", 0, 0, "CASH", 3000L));          // invalid -> skip
        Models.MergeStats ms = LedgerEngine.mergeImportedBills(mSt, inc, false, 10000L);
        assertEq("merge added", 1, ms.added);
        assertEq("merge updated", 1, ms.updated);
        assertEq("merge kept", 1, ms.keptLocal);
        assertEq("merge skipped", 1, ms.skippedInvalid);
        assertEq("m1 kept local", "Alpha", LedgerEngine.findBill(mSt, "m1").party);
        assertEq("m2 updated newer", "Beta New", LedgerEngine.findBill(mSt, "m2").party);

        // 13. Bill sort modes (Newest, Oldest, Serial, Highest) & Paper Queue serial order
        List<Models.Bill> sortSrc = new ArrayList<>();
        sortSrc.add(bill("s1", "A", "C", "515", "2026-12-10", 5000, 0, "CASH", 10));
        sortSrc.add(bill("s2", "B", "C", "32", "2026-11-17", 20000, 0, "CASH", 20));
        sortSrc.add(bill("s3", "C", "C", "005", "2026-12-15", 1000, 0, "CASH", 30));
        assertEq("sort newest", "s3", LedgerEngine.filterAndSortBills(sortSrc, "ALL", "", false, "2026-12-19", LedgerEngine.BILL_SORT_NEWEST).get(0).id);
        assertEq("sort oldest", "s2", LedgerEngine.filterAndSortBills(sortSrc, "ALL", "", false, "2026-12-19", LedgerEngine.BILL_SORT_OLDEST).get(0).id);
        assertEq("sort serial", "s3", LedgerEngine.filterAndSortBills(sortSrc, "ALL", "", false, "2026-12-19", LedgerEngine.BILL_SORT_SERIAL).get(0).id);
        assertEq("sort highest", "s2", LedgerEngine.filterAndSortBills(sortSrc, "ALL", "", false, "2026-12-19", LedgerEngine.BILL_SORT_HIGHEST).get(0).id);

        Models.AppState pqSt = new Models.AppState();
        Models.PaperQueueItem q1 = new Models.PaperQueueItem(); q1.id = "q1"; q1.challanNo = "851";
        Models.PaperQueueItem q2 = new Models.PaperQueueItem(); q2.id = "q2"; q2.challanNo = "32";
        Models.PaperQueueItem q3 = new Models.PaperQueueItem(); q3.id = "q3"; q3.challanNo = "515";
        pqSt.paperQueue.add(q1); pqSt.paperQueue.add(q2); pqSt.paperQueue.add(q3);
        List<Models.PaperQueueItem> pqSorted = LedgerEngine.getSortedPaperQueue(pqSt);
        assertEq("pq first 32", "32", pqSorted.get(0).challanNo);
        assertEq("pq second 515", "515", pqSorted.get(1).challanNo);
        assertEq("pq third 851", "851", pqSorted.get(2).challanNo);

        // 14. Raw JSON array snapshot import + malformed JSON throws cleanly
        String rawArr = "[{\"id\":\"x1\",\"party\":\"Raj\",\"city\":\"Pune\",\"challanNo\":\"9\",\"amount\":1500,\"paid\":0,\"type\":\"CASH\",\"date\":\"2026-12-01\"}]";
        SnapshotCodec.ParsedSnapshot rawParsed = SnapshotCodec.decodeSnapshot(rawArr, null);
        assertEq("raw array bills", 1, rawParsed.bills.size());
        boolean threw = false;
        try { MiniJson.parse("{bad json"); } catch (IllegalArgumentException e) { threw = true; }
        assertTrue("malformed json throws", threw);

        // 15. Void mistaken/duplicate bill (24h bin, NOT added to Paper Tear-Off Checklist, preserves prevPaid)
        Models.AppState voidSt = new Models.AppState();
        voidSt.bills.add(bill("v1", "Mistake Traders", "Surat", "999", "2026-12-19", 5000, 1000, "CASH", 50L));
        Models.UndoSnapshot undoVoid = LedgerEngine.voidBill(voidSt, "v1", 200L);
        assertTrue("void succeeded", undoVoid != null);
        assertEq("void removed from active", 0, voidSt.bills.size());
        assertEq("void added to bin", 1, voidSt.bin.size());
        assertEq("void NOT added to paper queue", 0, voidSt.paperQueue.size());
        Models.Bill voidRestored = LedgerEngine.restoreFromBin(voidSt, "v1", 300L);
        assertEq("void restored exact prevPaid", 1000.0, voidRestored.paid);
        assertEq("void restored rem", 4000.0, voidRestored.remaining());

        // 16. v2.2.0 hardening: fresh flagSecure default, snapshotCopy isolation, PIN lockout roundtrip
        Models.AppState freshSt = new Models.AppState();
        assertTrue("fresh flagSecure default true", freshSt.flagSecure);
        assertEq("fresh pinFailedAttempts 0", 0, freshSt.pinFailedAttempts);
        assertEq("fresh pinLockoutUntilMs 0", 0L, freshSt.pinLockoutUntilMs);
        assertTrue("decode empty state defaults flagSecure true", SnapshotCodec.decodeState("{}").flagSecure);

        Models.AppState origSt = new Models.AppState();
        origSt.bills.add(bill("c1", "Copy Co", "Indore", "77", "2026-12-18", 4000, 500, "CASH", 100L));
        Models.BinEntry be = new Models.BinEntry();
        be.bill = bill("cb1", "Bin Co", "Pune", "78", "2026-12-10", 2000, 2000, "GST", 90L);
        be.deletedAt = 500L;
        origSt.bin.add(be);
        Models.PaperQueueItem pq = new Models.PaperQueueItem();
        pq.id = "pq1"; pq.challanNo = "78"; pq.party = "Bin Co"; pq.amount = 2000;
        origSt.paperQueue.add(pq);
        origSt.pinFailedAttempts = 6;
        origSt.pinLockoutUntilMs = 123456789L;

        Models.AppState copySt = origSt.snapshotCopy();
        origSt.bills.get(0).party = "Mutated";
        origSt.bills.clear();
        origSt.bin.get(0).bill.party = "Mutated Bin";
        origSt.bin.clear();
        origSt.paperQueue.get(0).party = "Mutated PQ";
        origSt.paperQueue.clear();
        assertEq("copy bills isolated count", 1, copySt.bills.size());
        assertEq("copy bill field isolated", "Copy Co", copySt.bills.get(0).party);
        assertEq("copy bin isolated", "Bin Co", copySt.bin.get(0).bill.party);
        assertEq("copy pq isolated", "Bin Co", copySt.paperQueue.get(0).party);
        assertEq("copy lockout attempts", 6, copySt.pinFailedAttempts);
        assertEq("copy lockout until", 123456789L, copySt.pinLockoutUntilMs);

        // Lockout fields persist in local state JSON, excluded from portable snapshot
        Models.AppState lockRt = SnapshotCodec.decodeState(SnapshotCodec.encodeState(copySt));
        assertEq("state pinFailedAttempts rt", 6, lockRt.pinFailedAttempts);
        assertEq("state pinLockoutUntilMs rt", 123456789L, lockRt.pinLockoutUntilMs);
        String portableSnap = SnapshotCodec.encodeSnapshot(copySt, 5000L, bridge);
        assertTrue("portable snapshot excludes pinFailedAttempts", !portableSnap.contains("pinFailedAttempts"));
        assertTrue("portable snapshot excludes pinLockoutUntilMs", !portableSnap.contains("pinLockoutUntilMs"));

        // 17. v2.3.0: removeFromBin (unified 24h recovery bin tear-off check) & settle without duplicate queue
        Models.AppState v23St = new Models.AppState();
        Models.Bill sBill = bill("s99", "Ledger Co", "Surat", "901", "2026-12-19", 9000, 0, "CASH", 10L);
        sBill.photoFile = "s99.jpg";
        v23St.bills.add(sBill);
        Models.UndoSnapshot uNoPq = LedgerEngine.settleSingleBill(v23St, "s99", false, 1000L);
        assertTrue("settle without paper queue ok", uNoPq != null);
        assertEq("no duplicate paper queue created", 0, v23St.paperQueue.size());
        assertEq("bill moved to 24h bin", 1, v23St.bin.size());
        String removedPhoto = LedgerEngine.removeFromBin(v23St, "s99");
        assertEq("removeFromBin returns photo", "s99.jpg", removedPhoto);
        assertEq("bin empty after tear-off clear", 0, v23St.bin.size());
        LedgerEngine.restoreUndo(v23St, uNoPq);
        assertEq("undo brings bill back", 1, v23St.bills.size());
        assertEq("undo clears bin", 0, v23St.bin.size());

        // 18. v2.4.0: biometricEnabled & persistent external auto-backup folder fields
        Models.AppState v24St = new Models.AppState();
        v24St.biometricEnabled = true;
        v24St.backupTreeUri = "content://com.android.externalstorage.documents/tree/primary%3ADownload%2FDeskPadBackup";
        v24St.backupFolderLabel = "Download/DeskPadBackup";
        v24St.lastAutoBackupAt = 987654321L;
        Models.AppState v24Copy = v24St.snapshotCopy();
        assertTrue("copy biometricEnabled", v24Copy.biometricEnabled);
        assertEq("copy backupFolderLabel", "Download/DeskPadBackup", v24Copy.backupFolderLabel);
        assertEq("copy lastAutoBackupAt", 987654321L, v24Copy.lastAutoBackupAt);
        Models.AppState v24Rt = SnapshotCodec.decodeState(SnapshotCodec.encodeState(v24St));
        assertTrue("state biometricEnabled rt", v24Rt.biometricEnabled);
        assertEq("state backupTreeUri rt", v24St.backupTreeUri, v24Rt.backupTreeUri);
        assertEq("state backupFolderLabel rt", "Download/DeskPadBackup", v24Rt.backupFolderLabel);
        assertEq("state lastAutoBackupAt rt", 987654321L, v24Rt.lastAutoBackupAt);
        String v24Snap = SnapshotCodec.encodeSnapshot(v24St, 5000L, bridge);
        assertTrue("portable snapshot excludes biometricEnabled", !v24Snap.contains("biometricEnabled"));
        assertTrue("portable snapshot excludes backupTreeUri", !v24Snap.contains("backupTreeUri"));

        System.out.println("Tests passed=" + passed + ", failed=" + failed);
        if (failed > 0) System.exit(1);
    }
}
