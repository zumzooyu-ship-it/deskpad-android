package com.deskpad.offline.core;

import com.deskpad.offline.model.Models;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Serializes/deserializes AppState (compact local JSON with photo filenames)
 * and portable ChallanDesk v2 snapshots (embedded data:image base64 URIs).
 * 100% pure Java with zero Android dependencies.
 */
public final class SnapshotCodec {
    private SnapshotCodec() {}

    public interface PhotoBridge {
        /** Return data:image/... URI for a stored local photoFile, or null if missing. */
        String readPhotoAsDataUri(String photoFile);

        /** Decode and persist a data:image/... URI into local photo storage; return filename or null. */
        String saveDataUriAsPhoto(String dataUri, String billId);
    }

    public static final class ParsedSnapshot {
        public List<Models.Bill> bills = new ArrayList<>();
        public String exportedAt = "";
        public int version = 2;
        public int photoCount = 0;
        public int partyCount = 0;
    }

    // ---- Internal Local State JSON (lightweight: photos referenced by filename) ----

    public static String encodeState(Models.AppState state) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("version", 2);
        root.put("pinHash", safe(state.pinHash));
        root.put("pinSalt", safe(state.pinSalt));
        root.put("autoLock", state.autoLock);
        root.put("flagSecure", state.flagSecure);
        root.put("defaultDocMode", state.defaultDocMode);
        root.put("biometricEnabled", state.biometricEnabled);
        root.put("backupTreeUri", safe(state.backupTreeUri));
        root.put("backupFolderLabel", safe(state.backupFolderLabel));
        root.put("lastAutoBackupAt", state.lastAutoBackupAt);
        root.put("isDemo", state.isDemo);
        root.put("lastExportAt", state.lastExportAt);
        root.put("lastChallanNo", safe(state.lastChallanNo));
        root.put("lastCashSerial", safe(state.lastCashSerial));
        root.put("lastGstSerial", safe(state.lastGstSerial));
        root.put("pinFailedAttempts", state.pinFailedAttempts);
        root.put("pinLockoutUntilMs", state.pinLockoutUntilMs);

        List<Object> bills = new ArrayList<>();
        for (Models.Bill b : state.bills) bills.add(encodeBillLocal(b));
        root.put("bills", bills);

        List<Object> bin = new ArrayList<>();
        for (Models.BinEntry e : state.bin) {
            if (e == null || e.bill == null) continue;
            Map<String, Object> bm = new LinkedHashMap<>();
            bm.put("bill", encodeBillLocal(e.bill));
            bm.put("deletedAt", e.deletedAt);
            bm.put("prevPaid", e.prevPaid);
            bm.put("paperQueueId", e.paperQueueId);
            bin.add(bm);
        }
        root.put("bin", bin);

        List<Object> pq = new ArrayList<>();
        for (Models.PaperQueueItem it : state.paperQueue) {
            if (it == null) continue;
            Map<String, Object> pm = new LinkedHashMap<>();
            pm.put("id", safe(it.id));
            pm.put("billId", safe(it.billId));
            pm.put("challanNo", safe(it.challanNo));
            pm.put("party", safe(it.party));
            pm.put("city", safe(it.city));
            pm.put("type", safe(it.type));
            pm.put("amount", it.amount);
            pm.put("settledAt", it.settledAt);
            pq.add(pm);
        }
        root.put("paperQueue", pq);

        return MiniJson.stringify(root);
    }

    public static Models.AppState decodeState(String json) {
        Map<String, Object> root = MiniJson.asMap(MiniJson.parse(json));
        if (root == null) throw new IllegalArgumentException("State root is not an object");
        Models.AppState st = new Models.AppState();
        st.pinHash = MiniJson.getString(root, "pinHash", "");
        st.pinSalt = MiniJson.getString(root, "pinSalt", "");
        st.autoLock = MiniJson.getBool(root, "autoLock", true);
        st.flagSecure = MiniJson.getBool(root, "flagSecure", true);
        st.defaultDocMode = MiniJson.getBool(root, "defaultDocMode", true);
        st.biometricEnabled = MiniJson.getBool(root, "biometricEnabled", false);
        st.backupTreeUri = MiniJson.getString(root, "backupTreeUri", "");
        st.backupFolderLabel = MiniJson.getString(root, "backupFolderLabel", "");
        st.lastAutoBackupAt = MiniJson.getLong(root, "lastAutoBackupAt", 0L);
        st.isDemo = MiniJson.getBool(root, "isDemo", false);
        st.lastExportAt = MiniJson.getLong(root, "lastExportAt", 0L);
        st.lastChallanNo = MiniJson.getString(root, "lastChallanNo", "");
        st.lastCashSerial = MiniJson.getString(root, "lastCashSerial", "");
        st.lastGstSerial = MiniJson.getString(root, "lastGstSerial", "");
        st.pinFailedAttempts = MiniJson.getInt(root, "pinFailedAttempts", 0);
        st.pinLockoutUntilMs = MiniJson.getLong(root, "pinLockoutUntilMs", 0L);

        List<Object> billsList = MiniJson.asList(root.get("bills"));
        if (billsList != null) {
            for (Object o : billsList) {
                Map<String, Object> m = MiniJson.asMap(o);
                if (m != null) st.bills.add(decodeBillLocal(m));
            }
        }

        List<Object> binList = MiniJson.asList(root.get("bin"));
        if (binList != null) {
            for (Object o : binList) {
                Map<String, Object> m = MiniJson.asMap(o);
                if (m == null) continue;
                Map<String, Object> bm = MiniJson.asMap(m.get("bill"));
                if (bm == null) continue;
                Models.BinEntry e = new Models.BinEntry();
                e.bill = decodeBillLocal(bm);
                e.deletedAt = MiniJson.getLong(m, "deletedAt", 0L);
                e.prevPaid = MiniJson.getDouble(m, "prevPaid", 0.0);
                Object pqId = m.get("paperQueueId");
                e.paperQueueId = pqId instanceof String ? (String) pqId : null;
                st.bin.add(e);
            }
        }

        List<Object> pqList = MiniJson.asList(root.get("paperQueue"));
        if (pqList != null) {
            for (Object o : pqList) {
                Map<String, Object> m = MiniJson.asMap(o);
                if (m == null) continue;
                Models.PaperQueueItem it = new Models.PaperQueueItem();
                it.id = MiniJson.getString(m, "id", FormatUtils.safeId("pq"));
                it.billId = MiniJson.getString(m, "billId", "");
                it.challanNo = MiniJson.getString(m, "challanNo", "");
                it.party = MiniJson.getString(m, "party", "");
                it.city = MiniJson.getString(m, "city", "");
                it.type = MiniJson.getString(m, "type", Models.TYPE_CASH);
                it.amount = MiniJson.getDouble(m, "amount", 0.0);
                it.settledAt = MiniJson.getLong(m, "settledAt", 0L);
                st.paperQueue.add(it);
            }
        }
        return st;
    }

    private static Map<String, Object> encodeBillLocal(Models.Bill b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", safe(b.id));
        m.put("party", safe(b.party));
        m.put("city", safe(b.city));
        m.put("challanNo", safe(b.challanNo));
        m.put("date", safe(b.date));
        m.put("amount", b.amount);
        m.put("paid", b.paid);
        m.put("type", b.isGst() ? Models.TYPE_GST : Models.TYPE_CASH);
        m.put("note", safe(b.note));
        m.put("photoFile", b.photoFile);
        m.put("photoRotation", b.photoRotation);
        m.put("createdAt", b.createdAt);
        m.put("updatedAt", b.updatedAt);
        return m;
    }

    private static Models.Bill decodeBillLocal(Map<String, Object> m) {
        Models.Bill b = new Models.Bill();
        b.id = MiniJson.getString(m, "id", FormatUtils.safeId("b"));
        b.party = MiniJson.getString(m, "party", "");
        b.city = MiniJson.getString(m, "city", "");
        b.challanNo = MiniJson.getString(m, "challanNo", "");
        b.date = MiniJson.getString(m, "date", FormatUtils.todayLocalIso());
        b.amount = MiniJson.getDouble(m, "amount", 0.0);
        b.paid = MiniJson.getDouble(m, "paid", 0.0);
        b.type = Models.TYPE_GST.equalsIgnoreCase(MiniJson.getString(m, "type", Models.TYPE_CASH))
                ? Models.TYPE_GST : Models.TYPE_CASH;
        b.note = MiniJson.getString(m, "note", "");
        Object pf = m.get("photoFile");
        b.photoFile = (pf instanceof String && !((String) pf).isEmpty()) ? (String) pf : null;
        b.photoRotation = MiniJson.getInt(m, "photoRotation", 0);
        b.createdAt = MiniJson.getLong(m, "createdAt", 0L);
        b.updatedAt = MiniJson.getLong(m, "updatedAt", b.createdAt);
        return b;
    }

    // ---- Portable ChallanDesk v2 Snapshot JSON (interoperable with HTML prototype) ----

    public static String encodeSnapshot(Models.AppState state, long nowMs, PhotoBridge photos) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("app", "ChallanDesk");
        root.put("version", 2);
        root.put("exportedAt", FormatUtils.formatIsoTimestampLocal(nowMs));

        List<Object> billsArr = new ArrayList<>();
        for (Models.Bill b : LedgerEngine.getActiveBills(state)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", safe(b.id));
            m.put("party", safe(b.party));
            m.put("city", safe(b.city));
            m.put("challanNo", safe(b.challanNo));
            m.put("date", safe(b.date));
            m.put("amount", b.amount);
            m.put("paid", b.paid);
            m.put("type", b.isGst() ? Models.TYPE_GST : Models.TYPE_CASH);
            m.put("note", safe(b.note));
            String dataUri = null;
            if (photos != null && b.photoFile != null && !b.photoFile.isEmpty()) {
                dataUri = photos.readPhotoAsDataUri(b.photoFile);
            }
            m.put("photo", dataUri);
            m.put("photoRotation", b.photoRotation);
            m.put("createdAt", b.createdAt);
            m.put("updatedAt", b.updatedAt > 0 ? b.updatedAt : b.createdAt);
            billsArr.add(m);
        }
        root.put("bills", billsArr);
        return MiniJson.stringify(root);
    }

    public static ParsedSnapshot decodeSnapshot(String json, PhotoBridge photos) {
        Object rootObj = MiniJson.parse(json);
        List<Object> billsArr;
        ParsedSnapshot parsed = new ParsedSnapshot();
        Map<String, Object> rootMap = MiniJson.asMap(rootObj);
        if (rootMap != null) {
            billsArr = MiniJson.asList(rootMap.get("bills"));
            parsed.exportedAt = MiniJson.getString(rootMap, "exportedAt", "");
            parsed.version = MiniJson.getInt(rootMap, "version", 2);
        } else {
            billsArr = MiniJson.asList(rootObj);
        }
        if (billsArr == null) {
            throw new IllegalArgumentException("Invalid snapshot file: missing bills list");
        }

        Map<String, Boolean> partySet = new LinkedHashMap<>();
        for (Object o : billsArr) {
            Map<String, Object> m = MiniJson.asMap(o);
            if (m == null) continue;
            Models.Bill b = decodeBillLocal(m);
            Object photoObj = m.get("photo");
            if (photos != null && photoObj instanceof String && isSafeImageDataUri((String) photoObj)) {
                String saved = photos.saveDataUriAsPhoto((String) photoObj, b.id);
                if (saved != null) {
                    b.photoFile = saved;
                    parsed.photoCount++;
                }
            } else if (b.photoFile != null && !b.photoFile.isEmpty()) {
                // Only keep photoFile if caller explicitly didn't embed photo URI (avoid bogus refs)
                b.photoFile = null;
            }
            if (b.amount > 0 && !b.party.isEmpty() && !b.challanNo.isEmpty()) {
                parsed.bills.add(b);
                partySet.put(FormatUtils.partyKeyOf(b.party, b.city), Boolean.TRUE);
            }
        }
        parsed.partyCount = partySet.size();
        return parsed;
    }

    public static boolean isSafeImageDataUri(String uri) {
        if (uri == null) return false;
        String u = uri.trim().toLowerCase();
        return u.startsWith("data:image/jpeg;base64,")
                || u.startsWith("data:image/jpg;base64,")
                || u.startsWith("data:image/png;base64,")
                || u.startsWith("data:image/webp;base64,")
                || u.startsWith("data:image/svg+xml");
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }
}
