package com.deskpad.offline.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure Java data models for ChallanDesk (DeskPad).
 * Zero Android dependencies so core logic is 100% JVM unit-testable.
 */
public final class Models {
    private Models() {}

    public static final String TYPE_CASH = "CASH";
    public static final String TYPE_GST = "GST";
    public static final long BIN_TTL_MS = 24L * 60L * 60L * 1000L;

    public static final class Bill {
        public String id = "";
        public String party = "";
        public String city = "";
        public String challanNo = "";
        public String date = ""; // YYYY-MM-DD (local date)
        public double amount = 0.0;
        public double paid = 0.0;
        public String type = TYPE_CASH;
        public String note = "";
        public String photoFile = null; // local JPEG filename in files/photos/
        public int photoRotation = 0;   // 0, 90, 180, 270
        public long createdAt = 0L;
        public long updatedAt = 0L;

        public Bill copy() {
            Bill b = new Bill();
            b.id = id;
            b.party = party;
            b.city = city;
            b.challanNo = challanNo;
            b.date = date;
            b.amount = amount;
            b.paid = paid;
            b.type = type;
            b.note = note;
            b.photoFile = photoFile;
            b.photoRotation = photoRotation;
            b.createdAt = createdAt;
            b.updatedAt = updatedAt;
            return b;
        }

        public double remaining() {
            double r = amount - paid;
            return r > 0.004 ? r : 0.0;
        }

        public boolean isPartial() {
            return paid > 0.004 && remaining() > 0.004;
        }

        public boolean isGst() {
            return TYPE_GST.equalsIgnoreCase(type);
        }
    }

    public static final class BinEntry {
        public Bill bill;
        public long deletedAt = 0L;
        public double prevPaid = 0.0;     // exact paid amount before settlement
        public String paperQueueId = null; // linked paper checklist entry (if added)

        public BinEntry copy() {
            BinEntry e = new BinEntry();
            e.bill = bill != null ? bill.copy() : null;
            e.deletedAt = deletedAt;
            e.prevPaid = prevPaid;
            e.paperQueueId = paperQueueId;
            return e;
        }
    }

    public static final class PaperQueueItem {
        public String id = "";
        public String billId = "";
        public String challanNo = "";
        public String party = "";
        public String city = "";
        public String type = TYPE_CASH;
        public double amount = 0.0;
        public long settledAt = 0L;

        public PaperQueueItem copy() {
            PaperQueueItem p = new PaperQueueItem();
            p.id = id;
            p.billId = billId;
            p.challanNo = challanNo;
            p.party = party;
            p.city = city;
            p.type = type;
            p.amount = amount;
            p.settledAt = settledAt;
            return p;
        }
    }

    public static final class PartyGroup {
        public String key = "";
        public String party = "";
        public String city = "";
        public double total = 0.0;
        public double cashTotal = 0.0;
        public double gstTotal = 0.0;
        public boolean hasPartial = false;
        public int oldestAgeDays = 0;
        public int overdueCount = 0;
        public List<Bill> bills = new ArrayList<>();
    }

    public static final class Summary {
        public double totalAll = 0.0;
        public double totalCash = 0.0;
        public double totalGst = 0.0;
        public int partyCount = 0;
        public int billCount = 0;
        public int overdueCount = 0;
        public double overdueTotal = 0.0;
    }

    public static final class AllocationLine {
        public Bill bill;
        public double beforeRemaining;
        public double applied;
        public double afterRemaining;
        public boolean willClear;
    }

    public static final class AllocationPreview {
        public double totalPending;
        public double amountEntered;
        public double excess;
        public int clearedCount;
        public List<AllocationLine> lines = new ArrayList<>();
    }

    public static final class UndoSnapshot {
        public List<Bill> bills;
        public List<BinEntry> bin;
        public List<PaperQueueItem> paperQueue;
        public String message;
    }

    public static final class MergeStats {
        public int added = 0;
        public int updated = 0;
        public int keptLocal = 0;
        public int skippedInvalid = 0;
    }

    public static final class AppState {
        public List<Bill> bills = new ArrayList<>();
        public List<BinEntry> bin = new ArrayList<>();
        public List<PaperQueueItem> paperQueue = new ArrayList<>();
        public String pinHash = "";
        public String pinSalt = "";
        public boolean autoLock = true;
        public boolean flagSecure = true; // default ON for fresh installs (toggleable in Settings)
        public boolean defaultDocMode = true;
        public boolean biometricEnabled = false;
        public String backupTreeUri = "";
        public String backupFolderLabel = "";
        public long lastAutoBackupAt = 0L;
        public boolean isDemo = false;
        public long lastExportAt = 0L;
        public String lastChallanNo = "";
        public String lastCashSerial = "";
        public String lastGstSerial = "";
        public int pinFailedAttempts = 0;
        public long pinLockoutUntilMs = 0L;

        public boolean hasPin() {
            return pinHash != null && !pinHash.isEmpty() && pinSalt != null && !pinSalt.isEmpty();
        }

        /** Deep copy for thread-safe background saving, GC, and snapshot export. */
        public AppState snapshotCopy() {
            AppState c = new AppState();
            c.bills = copyBills();
            c.bin = copyBin();
            c.paperQueue = copyPaperQueue();
            c.pinHash = pinHash;
            c.pinSalt = pinSalt;
            c.autoLock = autoLock;
            c.flagSecure = flagSecure;
            c.defaultDocMode = defaultDocMode;
            c.biometricEnabled = biometricEnabled;
            c.backupTreeUri = backupTreeUri;
            c.backupFolderLabel = backupFolderLabel;
            c.lastAutoBackupAt = lastAutoBackupAt;
            c.isDemo = isDemo;
            c.lastExportAt = lastExportAt;
            c.lastChallanNo = lastChallanNo;
            c.lastCashSerial = lastCashSerial;
            c.lastGstSerial = lastGstSerial;
            c.pinFailedAttempts = pinFailedAttempts;
            c.pinLockoutUntilMs = pinLockoutUntilMs;
            return c;
        }

        public List<Bill> copyBills() {
            List<Bill> out = new ArrayList<>(bills.size());
            for (Bill b : bills) out.add(b.copy());
            return out;
        }

        public List<BinEntry> copyBin() {
            List<BinEntry> out = new ArrayList<>(bin.size());
            for (BinEntry e : bin) out.add(e.copy());
            return out;
        }

        public List<PaperQueueItem> copyPaperQueue() {
            List<PaperQueueItem> out = new ArrayList<>(paperQueue.size());
            for (PaperQueueItem p : paperQueue) out.add(p.copy());
            return out;
        }
    }
}
