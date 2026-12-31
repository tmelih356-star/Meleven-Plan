package com.meleven.m11;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Production-grade Pure-Java Byte-Exact TLS IMAP4rev1 Client for Meleven Plan (Zero External JARs).
 * Fixes all classic IMAP pitfalls:
 * - Byte-exact {N} literal framing via BufferedInputStream (zero desync on Turkish UTF-8 / MIME!)
 * - Multi-line FETCH block assembly (accurately reads UID, FLAGS (\Seen), INTERNALDATE regardless of server ordering!)
 * - RFC 6154 \All special-use folder discovery (works for Gmail "All Mail" & Turkish "Tüm Postalar"!)
 * - Full recursive MIME parser (multipart/alternative/mixed/related, base64, quoted-printable, UTF-8/windows-1254/iso-8859-9)
 * - Chronological sorting via real INTERNALDATE + RFC 2822 Date parsing
 * - Mark Read/Unread & Delete support synced back to server
 */
public class StandaloneImapClient {

    private static final String PREFS = "meleven_imap_accounts_v1";
    private static final String KEY_ACCOUNTS = "accounts_json";
    private static final String KEY_SEEN_UIDS = "seen_uids_json";
    private static final String CACHE_FILE = "email_cache_v2.json";
    private static final Object LOCK = new Object();

    private static final Pattern MIME_WORD = Pattern.compile("=\\?([^?\\s]+)\\?([BbQq])\\?([^?\\s]*)\\?=");
    private static final Pattern ADJACENT_MIME_WS = Pattern.compile("\\?=\\s+=\\?");
    private static final Pattern EXISTS_PAT = Pattern.compile("\\*\\s+(\\d+)\\s+EXISTS", Pattern.CASE_INSENSITIVE);
    private static final Pattern UID_PAT = Pattern.compile("\\bUID\\s+(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern FLAGS_PAT = Pattern.compile("\\bFLAGS\\s*\\(([^)]*)\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern INTERNALDATE_PAT = Pattern.compile("\\bINTERNALDATE\\s+\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern LIT_END_PAT = Pattern.compile("\\{(\\d+)\\}$");
    private static final Pattern LIST_ALL_PAT = Pattern.compile("^\\*\\s+LIST\\s+\\(([^)]*)\\)\\s+(?:\"[^\"]*\"|NIL)\\s+(.+)$", Pattern.CASE_INSENSITIVE);

    private static final SimpleDateFormat[] DATE_FORMATS = new SimpleDateFormat[]{
            new SimpleDateFormat("dd-MMM-yyyy HH:mm:ss Z", Locale.US),
            new SimpleDateFormat("d-MMM-yyyy HH:mm:ss Z", Locale.US),
            new SimpleDateFormat("EEE, d MMM yyyy HH:mm:ss Z", Locale.US),
            new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US),
            new SimpleDateFormat("d MMM yyyy HH:mm:ss Z", Locale.US),
            new SimpleDateFormat("EEE, d MMM yyyy HH:mm:ss z", Locale.US),
            new SimpleDateFormat("d MMM yyyy HH:mm:ss z", Locale.US),
            new SimpleDateFormat("EEE, d MMM yyyy HH:mm Z", Locale.US)
    };

    public static String[] guessImapServer(String email) {
        String low = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        int at = low.lastIndexOf('@');
        String dom = at >= 0 ? low.substring(at + 1) : "";
        if (dom.equals("gmail.com") || dom.equals("googlemail.com")) {
            return new String[]{"imap.gmail.com", "993"};
        }
        if (dom.equals("outlook.com") || dom.equals("hotmail.com") || dom.equals("live.com")
                || dom.equals("msn.com") || dom.endsWith(".outlook.com") || dom.equals("windowslive.com")) {
            return new String[]{"outlook.office365.com", "993"};
        }
        if (dom.equals("yahoo.com") || dom.equals("ymail.com") || dom.endsWith(".yahoo.com")) {
            return new String[]{"imap.mail.yahoo.com", "993"};
        }
        if (dom.equals("icloud.com") || dom.equals("me.com") || dom.equals("mac.com")) {
            return new String[]{"imap.mail.me.com", "993"};
        }
        if (dom.equals("yandex.com") || dom.equals("yandex.ru") || dom.equals("yandex.com.tr")) {
            return new String[]{"imap.yandex.com", "993"};
        }
        return new String[]{dom.isEmpty() ? "" : ("imap." + dom), "993"};
    }

    private static String imapQuote(String s) {
        String v = s == null ? "" : s;
        return "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    // ==================== BYTE-EXACT IMAP STREAM SESSION ====================
    private static class ImapSession implements AutoCloseable {
        final SSLSocket sock;
        final BufferedInputStream in;
        final OutputStream out;
        int tagSeq = 0;

        ImapSession(String host, int port, int timeoutMs) throws Exception {
            sock = (SSLSocket) SSLSocketFactory.getDefault().createSocket(host, port);
            sock.setSoTimeout(timeoutMs);
            sock.startHandshake();
            in = new BufferedInputStream(sock.getInputStream(), 32768);
            out = sock.getOutputStream();
            // Read initial server greeting
            String greet = readLineAscii();
            if (greet == null) throw new IOException("IMAP sunucusu yanıt vermedi.");
        }

        String nextTag() {
            return "M" + (++tagSeq);
        }

        void sendCommand(String tag, String cmd) throws IOException {
            byte[] bytes = (tag + " " + cmd + "\r\n").getBytes(StandardCharsets.UTF_8);
            out.write(bytes);
            out.flush();
        }

        String readLineAscii() throws IOException {
            ByteArrayOutputStream bos = new ByteArrayOutputStream(128);
            int b;
            boolean gotAny = false;
            while ((b = in.read()) != -1) {
                gotAny = true;
                if (b == '\n') break;
                if (b != '\r') bos.write(b);
            }
            if (!gotAny && bos.size() == 0) return null;
            return new String(bos.toByteArray(), StandardCharsets.ISO_8859_1);
        }

        byte[] readExactBytes(int len) throws IOException {
            int safeLen = Math.max(0, Math.min(len, 2_000_000));
            byte[] buf = new byte[safeLen];
            int off = 0;
            while (off < safeLen) {
                int n = in.read(buf, off, safeLen - off);
                if (n <= 0) break;
                off += n;
            }
            if (len > safeLen) {
                long rem = len - safeLen;
                while (rem > 0) {
                    long sk = in.skip(rem);
                    if (sk <= 0) {
                        if (in.read() == -1) break;
                        rem--;
                    } else {
                        rem -= sk;
                    }
                }
            }
            if (off < safeLen) {
                byte[] trimmed = new byte[off];
                System.arraycopy(buf, 0, trimmed, 0, off);
                return trimmed;
            }
            return buf;
        }

        /**
         * Reads a full logical IMAP line including any {N} byte literals that belong to that response!
         */
        static class ImapResponseLine {
            String meta = "";
            final List<byte[]> literals = new ArrayList<>();
        }

        ImapResponseLine readLogicalResponse() throws IOException {
            String first = readLineAscii();
            if (first == null) return null;
            ImapResponseLine resp = new ImapResponseLine();
            StringBuilder meta = new StringBuilder(first);
            String cur = first;
            while (true) {
                Matcher lm = LIT_END_PAT.matcher(cur.trim());
                if (!lm.find()) break;
                int litLen = Integer.parseInt(lm.group(1));
                byte[] litBytes = readExactBytes(litLen);
                resp.literals.add(litBytes);
                String tail = readLineAscii();
                if (tail == null) break;
                meta.append(' ').append(tail);
                cur = tail;
            }
            resp.meta = meta.toString();
            return resp;
        }

        String login(String email, String password) throws IOException {
            String tag = nextTag();
            sendCommand(tag, "LOGIN " + imapQuote(email) + " " + imapQuote(password));
            ImapResponseLine line;
            while ((line = readLogicalResponse()) != null) {
                if (line.meta.startsWith(tag + " ")) {
                    if (line.meta.toUpperCase(Locale.ROOT).startsWith(tag + " OK")) {
                        return null; // success
                    }
                    return line.meta.substring(tag.length()).trim();
                }
            }
            return "Oturum sunucu tarafından kapatıldı.";
        }

        String discoverAllMailFolder() {
            try {
                String tag = nextTag();
                sendCommand(tag, "LIST \"\" \"*\"");
                ImapResponseLine line;
                String bestAll = null;
                while ((line = readLogicalResponse()) != null) {
                    if (line.meta.startsWith(tag + " ")) break;
                    Matcher m = LIST_ALL_PAT.matcher(line.meta);
                    if (m.find()) {
                        String attrs = m.group(1).toLowerCase(Locale.ROOT);
                        String rawName = m.group(2).trim();
                        if (rawName.startsWith("\"") && rawName.endsWith("\"") && rawName.length() >= 2) {
                            rawName = rawName.substring(1, rawName.length() - 1).replace("\\\"", "\"").replace("\\\\", "\\");
                        }
                        if (attrs.contains("\\all")) {
                            bestAll = rawName;
                        } else if (bestAll == null && (rawName.equalsIgnoreCase("[Gmail]/All Mail") || rawName.equalsIgnoreCase("Archive"))) {
                            bestAll = rawName;
                        }
                    }
                }
                return bestAll;
            } catch (Exception ignored) {
                return null;
            }
        }

        int selectFolder(String folderName, boolean writable) throws IOException {
            String tag = nextTag();
            String cmd = (writable ? "SELECT " : "EXAMINE ") + imapQuote(folderName);
            sendCommand(tag, cmd);
            int exists = -1;
            boolean ok = false;
            ImapResponseLine line;
            while ((line = readLogicalResponse()) != null) {
                Matcher em = EXISTS_PAT.matcher(line.meta);
                if (em.find()) exists = Integer.parseInt(em.group(1));
                if (line.meta.startsWith(tag + " ")) {
                    ok = line.meta.toUpperCase(Locale.ROOT).startsWith(tag + " OK");
                    break;
                }
            }
            return ok ? Math.max(0, exists) : -1;
        }

        boolean waitTagOk(String tag) throws IOException {
            ImapResponseLine line;
            while ((line = readLogicalResponse()) != null) {
                if (line.meta.startsWith(tag + " ")) {
                    return line.meta.toUpperCase(Locale.ROOT).startsWith(tag + " OK");
                }
            }
            return false;
        }

        void logoutQuietly() {
            try {
                String tag = nextTag();
                sendCommand(tag, "LOGOUT");
            } catch (Exception ignored) {}
        }

        @Override
        public void close() {
            logoutQuietly();
            try { sock.close(); } catch (Exception ignored) {}
        }
    }

    // ==================== ACCOUNT STORAGE ====================
    private static JSONArray loadAccountsInternal(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String raw = sp.getString(KEY_ACCOUNTS, "[]");
            return new JSONArray(raw != null ? raw : "[]");
        } catch (Exception ignored) {
            return new JSONArray();
        }
    }

    private static void saveAccountsInternal(Context ctx, JSONArray arr) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ACCOUNTS, arr.toString())
                .apply();
    }

    public static int getAccountCount(Context ctx) {
        synchronized (LOCK) {
            return loadAccountsInternal(ctx).length();
        }
    }

    public static String getPublicAccountsJson(Context ctx) {
        synchronized (LOCK) {
            JSONArray raw = loadAccountsInternal(ctx);
            JSONArray pub = new JSONArray();
            for (int i = 0; i < raw.length(); i++) {
                JSONObject a = raw.optJSONObject(i);
                if (a == null) continue;
                try {
                    JSONObject o = new JSONObject();
                    o.put("id", a.optString("id"));
                    o.put("email", a.optString("email"));
                    o.put("label", a.optString("label"));
                    o.put("host", a.optString("host"));
                    o.put("port", a.optInt("port", 993));
                    o.put("color", a.optString("color", "#ff6a00"));
                    o.put("isGoogle", a.optString("host", "").contains("gmail"));
                    pub.put(o);
                } catch (Exception ignored) {}
            }
            return pub.toString();
        }
    }

    public static String addAndTestAccount(Context ctx, String email, String password, String label, String customHost, int customPort, String color) {
        JSONObject res = new JSONObject();
        try {
            String em = email != null ? email.trim() : "";
            // Strip spaces/hyphens often copied from Google's 16-char App Password ("xxxx xxxx xxxx xxxx")
            String pw = password != null ? password.trim().replaceAll("[\\s\\u00A0]+", "") : "";
            if (!em.contains("@") || pw.isEmpty()) {
                res.put("ok", false);
                res.put("error", "E-posta adresi ve 16 haneli Uygulama Şifresi gerekli.");
                return res.toString();
            }
            String[] guessed = guessImapServer(em);
            String host = (customHost != null && !customHost.trim().isEmpty()) ? customHost.trim() : guessed[0];
            int port = customPort > 0 ? customPort : Integer.parseInt(guessed[1]);
            if (host.isEmpty()) {
                res.put("ok", false);
                res.put("error", "IMAP sunucu adresi belirlenemedi, elle gir.");
                return res.toString();
            }

            String testErr = testImapLogin(host, port, em, pw);
            if (testErr != null) {
                res.put("ok", false);
                res.put("error", testErr);
                return res.toString();
            }

            String id = "em_" + System.currentTimeMillis() + "_" + Math.abs(em.hashCode() % 10000);
            String cleanLabel = (label != null && !label.trim().isEmpty()) ? label.trim() : em.split("@")[0];
            String accColor = (color != null && color.startsWith("#")) ? color : (host.contains("gmail") ? "#4285f4" : "#ff6a00");

            synchronized (LOCK) {
                JSONArray arr = loadAccountsInternal(ctx);
                JSONArray next = new JSONArray();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null && !em.equalsIgnoreCase(o.optString("email"))) {
                        next.put(o);
                    }
                }
                JSONObject item = new JSONObject();
                item.put("id", id);
                item.put("email", em);
                item.put("password", pw);
                item.put("label", cleanLabel);
                item.put("host", host);
                item.put("port", port);
                item.put("color", accColor);
                next.put(item);
                saveAccountsInternal(ctx, next);
            }

            // If it's a Google account, also register it in GoogleAccountManager for Calendar sync
            if (host.contains("gmail")) {
                GoogleAccountManager.addAccount(ctx, em);
            }
            // Start background automatic email checking right away!
            EmailSyncReceiver.ensureScheduled(ctx);

            res.put("ok", true);
            res.put("id", id);
            res.put("email", em);
            res.put("message", em + " başarıyla bağlandı! Mailler çekiliyor...");
            return res.toString();
        } catch (Exception e) {
            try {
                res.put("ok", false);
                res.put("error", "Bağlantı hatası: " + (e.getMessage() != null ? e.getMessage() : "Bilinmeyen hata"));
            } catch (Exception ignored) {}
            return res.toString();
        }
    }

    public static void removeAccount(Context ctx, String accountId) {
        if (accountId == null || accountId.isEmpty()) return;
        synchronized (LOCK) {
            JSONArray arr = loadAccountsInternal(ctx);
            JSONArray next = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && !accountId.equals(o.optString("id"))) {
                    next.put(o);
                }
            }
            saveAccountsInternal(ctx, next);

            JSONArray cached = loadCachedEmailsArray(ctx);
            JSONArray cleanMail = new JSONArray();
            for (int i = 0; i < cached.length(); i++) {
                JSONObject m = cached.optJSONObject(i);
                if (m != null && !accountId.equals(m.optString("accountId"))) {
                    cleanMail.put(m);
                }
            }
            saveCachedEmailsArray(ctx, cleanMail);
        }
    }

    private static String testImapLogin(String host, int port, String email, String pass) {
        try (ImapSession sess = new ImapSession(host, port, 12000)) {
            String err = sess.login(email, pass);
            if (err == null) {
                int exists = sess.selectFolder("INBOX", false);
                if (exists < 0) {
                    return "Giriş başarılı ancak Gelen Kutusu (IMAP) açılamadı. Gmail Ayarları'ndan IMAP'in açık olduğundan emin ol.";
                }
                return null;
            }
            String low = err.toLowerCase(Locale.ROOT);
            if (host.contains("gmail")) {
                if (low.contains("application-specific") || low.contains("invalid credentials") || low.contains("authenticationfailed")) {
                    return "Google normal şifreni değil, 16 haneli 'Uygulama Şifresi'ni ister. Yukarıdaki mavi butondan 5 saniyede oluşturup Panodan Yapıştır'a dokun!";
                }
                if (low.contains("imap") && low.contains("disabled")) {
                    return "Gmail hesabında IMAP kapalı görünüyor. Gmail → Ayarlar → Yönlendirme ve POP/IMAP'ten IMAP'i aç.";
                }
                return "Gmail girişi reddedildi: " + err;
            }
            return "Giriş reddedildi (E-posta veya Uygulama Şifresi hatalı): " + err;
        } catch (Exception e) {
            return "Sunucuya bağlanılamadı (" + host + ":" + port + "): " + (e.getMessage() != null ? e.getMessage() : "Ağ hatası");
        }
    }

    // ==================== CACHE HELPERS ====================
    private static JSONArray loadCachedEmailsArray(Context ctx) {
        File f = new File(ctx.getFilesDir(), CACHE_FILE);
        if (!f.isFile()) return new JSONArray();
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[(int) Math.min(f.length(), 4_000_000)];
            int n = fis.read(buf);
            if (n > 0) return new JSONArray(new String(buf, 0, n, StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
        return new JSONArray();
    }

    private static void saveCachedEmailsArray(Context ctx, JSONArray arr) {
        try (FileOutputStream fos = new FileOutputStream(new File(ctx.getFilesDir(), CACHE_FILE))) {
            fos.write(arr.toString().getBytes(StandardCharsets.UTF_8));
            fos.flush();
        } catch (Exception ignored) {}
    }

    public static String getCachedEmailsJson(Context ctx) {
        synchronized (LOCK) {
            return loadCachedEmailsArray(ctx).toString();
        }
    }

    // ==================== SYNC ALL ACCOUNTS ====================
    public static String syncAllAccounts(Context ctx, boolean notifyNew) {
        return syncAllAccounts(ctx, notifyNew, "inbox", 50);
    }

    public static String syncAllAccounts(Context ctx, boolean notifyNew, String folderMode, int maxPerAccount) {
        int limit = Math.max(10, Math.min(150, maxPerAccount));
        String mode = "all".equalsIgnoreCase(folderMode) ? "all" : "inbox";

        JSONArray accounts;
        synchronized (LOCK) {
            accounts = loadAccountsInternal(ctx);
        }
        List<JSONObject> merged = new ArrayList<>();
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> seenSet = new HashSet<>();
        boolean hadSeenBefore = false;
        try {
            JSONArray sArr = new JSONArray(sp.getString(KEY_SEEN_UIDS, "[]"));
            hadSeenBefore = sArr.length() > 0;
            for (int i = 0; i < sArr.length(); i++) seenSet.add(sArr.optString(i));
        } catch (Exception ignored) {}

        Set<String> nextSeen = new HashSet<>(seenSet);
        List<String> errors = new ArrayList<>();
        int newNotifsPosted = 0;

        for (int i = 0; i < accounts.length(); i++) {
            JSONObject acc = accounts.optJSONObject(i);
            if (acc == null) continue;
            try {
                List<JSONObject> msgs = fetchLatestForAccount(acc, mode, limit);
                for (JSONObject m : msgs) {
                    merged.add(m);
                    String key = acc.optString("id") + ":" + m.optString("folder", "INBOX") + ":" + m.optString("uid");
                    if (hadSeenBefore && notifyNew && !seenSet.contains(key) && m.optBoolean("unread", false) && newNotifsPosted < 4) {
                        newNotifsPosted++;
                        String fromName = m.optString("fromName", acc.optString("label"));
                        String subj = m.optString("subject", "Yeni e-posta");
                        String notifTitle = "📧 " + fromName;
                        String notifBody = subj + " (" + acc.optString("email") + ")";
                        PlanAlarmReceiver.postMailOrGoogleNotification(ctx, notifTitle, notifBody, 7000 + Math.abs(key.hashCode() % 900));
                        NotificationVaultStore.saveCaptured(ctx, "meleven.email", acc.optString("label", "E-Posta"), notifTitle, notifBody, System.currentTimeMillis(), acc.optString("email"));
                        if (acc.optString("host", "").contains("gmail")) {
                            GoogleAccountManager.recordDirectGoogleFeedItem(ctx, acc.optString("email"), "gmail", "Gmail", fromName, subj, System.currentTimeMillis());
                        }
                    }
                    nextSeen.add(key);
                }
            } catch (Exception e) {
                errors.add(acc.optString("email") + ": " + (e.getMessage() != null ? e.getMessage() : "Bağlantı hatası"));
            }
        }

        // True chronological sort newest-first across ALL connected accounts!
        Collections.sort(merged, (a, b) -> Long.compare(b.optLong("sortTs", 0L), a.optLong("sortTs", 0L)));

        JSONArray outArr = new JSONArray();
        for (JSONObject m : merged) outArr.put(m);

        synchronized (LOCK) {
            if (outArr.length() > 0 || accounts.length() == 0) {
                saveCachedEmailsArray(ctx, outArr);
            }
            JSONArray sOut = new JSONArray();
            int cap = 0;
            for (String k : nextSeen) {
                sOut.put(k);
                if (++cap > 1200) break;
            }
            sp.edit().putString(KEY_SEEN_UIDS, sOut.toString()).apply();
        }

        JSONObject result = new JSONObject();
        try {
            result.put("ok", true);
            result.put("emails", outArr);
            result.put("accountCount", accounts.length());
            result.put("folderMode", mode);
            result.put("newCount", newNotifsPosted);
            result.put("errors", new JSONArray(errors));
        } catch (Exception ignored) {}
        return result.toString();
    }

    private static List<JSONObject> fetchLatestForAccount(JSONObject acc, String folderMode, int maxCount) throws Exception {
        String host = acc.optString("host");
        int port = acc.optInt("port", 993);
        String email = acc.optString("email");
        String pass = acc.optString("password");
        String accId = acc.optString("id");
        String accLabel = acc.optString("label");
        String accColor = acc.optString("color", "#ff6a00");

        List<JSONObject> items = new ArrayList<>();
        try (ImapSession sess = new ImapSession(host, port, 16000)) {
            String loginErr = sess.login(email, pass);
            if (loginErr != null) throw new RuntimeException("Giriş hatası: " + loginErr);

            String targetFolder = "INBOX";
            if ("all".equals(folderMode)) {
                String allMail = sess.discoverAllMailFolder();
                if (allMail != null && !allMail.isEmpty()) targetFolder = allMail;
            }

            int exists = sess.selectFolder(targetFolder, false);
            if (exists < 0 && !"INBOX".equals(targetFolder)) {
                targetFolder = "INBOX";
                exists = sess.selectFolder(targetFolder, false);
            }
            if (exists <= 0) return items;

            int start = Math.max(1, exists - maxCount + 1);
            String tag = sess.nextTag();
            sess.sendCommand(tag, "FETCH " + start + ":" + exists + " (UID FLAGS INTERNALDATE BODY.PEEK[HEADER.FIELDS (FROM TO SUBJECT DATE)])");

            ImapSession.ImapResponseLine line;
            int seqIdx = 0;
            while ((line = sess.readLogicalResponse()) != null) {
                if (line.meta.startsWith(tag + " ")) break;
                if (!line.meta.startsWith("* ") || !line.meta.toUpperCase(Locale.ROOT).contains(" FETCH ")) {
                    continue;
                }
                JSONObject item = new JSONObject();
                item.put("accountId", accId);
                item.put("accountEmail", email);
                item.put("accountLabel", accLabel);
                item.put("accountColor", accColor);
                item.put("folder", targetFolder);

                Matcher um = UID_PAT.matcher(line.meta);
                item.put("uid", um.find() ? um.group(1) : String.valueOf(start + seqIdx));

                Matcher fm = FLAGS_PAT.matcher(line.meta);
                String flagsStr = fm.find() ? fm.group(1).toUpperCase(Locale.ROOT) : "";
                item.put("unread", !flagsStr.contains("\\SEEN"));
                item.put("starred", flagsStr.contains("\\FLAGGED"));

                long ts = 0L;
                Matcher idm = INTERNALDATE_PAT.matcher(line.meta);
                if (idm.find()) {
                    ts = parseEmailDateMs(idm.group(1));
                }

                byte[] hdrBytes = line.literals.isEmpty() ? new byte[0] : line.literals.get(0);
                String rawHeaders = new String(hdrBytes, StandardCharsets.UTF_8);
                Map<String, String> h = parseHeaders(rawHeaders);

                String rawFrom = decodeMimeWords(h.getOrDefault("from", "Bilinmeyen Gönderen"));
                String subject = decodeMimeWords(h.getOrDefault("subject", "(Konusuz)"));
                String rawDate = h.getOrDefault("date", "").trim();
                if (ts <= 0L && !rawDate.isEmpty()) {
                    ts = parseEmailDateMs(rawDate);
                }
                if (ts <= 0L) {
                    ts = System.currentTimeMillis() - (maxCount - seqIdx) * 60_000L;
                }

                String fromName = rawFrom;
                int lt = rawFrom.indexOf('<');
                if (lt > 0) fromName = rawFrom.substring(0, lt).replace("\"", "").trim();
                if (fromName.isEmpty()) fromName = rawFrom.replace("<", "").replace(">", "").trim();

                item.put("from", rawFrom);
                item.put("fromName", fromName);
                item.put("subject", subject.isEmpty() ? "(Konusuz)" : subject);
                item.put("sortTs", ts);
                item.put("dateText", formatShortTrDate(ts));
                items.add(item);
                seqIdx++;
            }
        }
        Collections.reverse(items);
        return items;
    }

    // ==================== FETCH FULL EMAIL BODY (RECURSIVE MIME!) ====================
    public static String fetchEmailBody(Context ctx, String accountId, String uid) {
        return fetchEmailBody(ctx, accountId, uid, "INBOX");
    }

    public static String fetchEmailBody(Context ctx, String accountId, String uid, String folder) {
        JSONObject res = new JSONObject();
        try {
            JSONObject acc = findAccountById(ctx, accountId);
            if (acc == null) {
                res.put("ok", false);
                res.put("error", "Hesap bulunamadı.");
                return res.toString();
            }
            String cleanUid = uid == null ? "" : uid.replaceAll("[^0-9]", "");
            if (cleanUid.isEmpty()) {
                res.put("ok", false);
                res.put("error", "Geçersiz e-posta kimliği.");
                return res.toString();
            }
            String targetFolder = (folder != null && !folder.trim().isEmpty()) ? folder.trim() : "INBOX";

            byte[] rawMsgBytes = new byte[0];
            try (ImapSession sess = new ImapSession(acc.optString("host"), acc.optInt("port", 993), 18000)) {
                String loginErr = sess.login(acc.optString("email"), acc.optString("password"));
                if (loginErr != null) throw new RuntimeException("Giriş hatası");

                int ex = sess.selectFolder(targetFolder, false);
                if (ex < 0 && !"INBOX".equals(targetFolder)) {
                    sess.selectFolder("INBOX", false);
                }

                // Fetch up to 260 KB of full RFC822 message (headers + full MIME parts)
                String tag = sess.nextTag();
                sess.sendCommand(tag, "UID FETCH " + cleanUid + " (BODY.PEEK[]<0.262144>)");
                ImapSession.ImapResponseLine line;
                while ((line = sess.readLogicalResponse()) != null) {
                    if (line.meta.startsWith(tag + " ")) break;
                    if (!line.literals.isEmpty()) {
                        rawMsgBytes = line.literals.get(0);
                    }
                }
            }

            ParsedBody parsed = parseMimeMessage(rawMsgBytes);
            res.put("ok", true);
            res.put("body", !parsed.plainText.isEmpty() ? parsed.plainText : "(Bu e-postada okunabilir metin bulunamadı)");
            res.put("html", parsed.safeHtml);
            return res.toString();
        } catch (Exception e) {
            try {
                res.put("ok", false);
                res.put("error", "E-posta açılamadı: " + (e.getMessage() != null ? e.getMessage() : "Hata"));
            } catch (Exception ignored) {}
            return res.toString();
        }
    }

    // ==================== MARK READ / DELETE ====================
    public static String setEmailSeen(Context ctx, String accountId, String uid, String folder, boolean seen) {
        JSONObject res = new JSONObject();
        try {
            JSONObject acc = findAccountById(ctx, accountId);
            if (acc == null) {
                res.put("ok", false);
                res.put("error", "Hesap bulunamadı.");
                return res.toString();
            }
            String cleanUid = uid == null ? "" : uid.replaceAll("[^0-9]", "");
            String targetFolder = (folder != null && !folder.trim().isEmpty()) ? folder.trim() : "INBOX";

            try (ImapSession sess = new ImapSession(acc.optString("host"), acc.optInt("port", 993), 12000)) {
                String loginErr = sess.login(acc.optString("email"), acc.optString("password"));
                if (loginErr != null) throw new RuntimeException(loginErr);
                if (sess.selectFolder(targetFolder, true) < 0) sess.selectFolder("INBOX", true);
                String tag = sess.nextTag();
                sess.sendCommand(tag, "UID STORE " + cleanUid + (seen ? " +FLAGS.SILENT (\\Seen)" : " -FLAGS.SILENT (\\Seen)"));
                boolean ok = sess.waitTagOk(tag);
                res.put("ok", ok);
            }
            // Update local cache immediately
            synchronized (LOCK) {
                JSONArray cached = loadCachedEmailsArray(ctx);
                for (int i = 0; i < cached.length(); i++) {
                    JSONObject m = cached.optJSONObject(i);
                    if (m != null && accountId.equals(m.optString("accountId")) && cleanUid.equals(m.optString("uid"))) {
                        m.put("unread", !seen);
                    }
                }
                saveCachedEmailsArray(ctx, cached);
            }
            return res.toString();
        } catch (Exception e) {
            try { res.put("ok", false); res.put("error", e.getMessage()); } catch (Exception ignored) {}
            return res.toString();
        }
    }

    public static String deleteEmail(Context ctx, String accountId, String uid, String folder) {
        JSONObject res = new JSONObject();
        try {
            JSONObject acc = findAccountById(ctx, accountId);
            if (acc == null) {
                res.put("ok", false);
                res.put("error", "Hesap bulunamadı.");
                return res.toString();
            }
            String cleanUid = uid == null ? "" : uid.replaceAll("[^0-9]", "");
            String targetFolder = (folder != null && !folder.trim().isEmpty()) ? folder.trim() : "INBOX";

            try (ImapSession sess = new ImapSession(acc.optString("host"), acc.optInt("port", 993), 12000)) {
                String loginErr = sess.login(acc.optString("email"), acc.optString("password"));
                if (loginErr != null) throw new RuntimeException(loginErr);
                if (sess.selectFolder(targetFolder, true) < 0) sess.selectFolder("INBOX", true);
                String t1 = sess.nextTag();
                sess.sendCommand(t1, "UID STORE " + cleanUid + " +FLAGS.SILENT (\\Deleted)");
                sess.waitTagOk(t1);
                String t2 = sess.nextTag();
                sess.sendCommand(t2, "EXPUNGE");
                sess.waitTagOk(t2);
                res.put("ok", true);
            }
            synchronized (LOCK) {
                JSONArray cached = loadCachedEmailsArray(ctx);
                JSONArray next = new JSONArray();
                for (int i = 0; i < cached.length(); i++) {
                    JSONObject m = cached.optJSONObject(i);
                    if (m != null && !(accountId.equals(m.optString("accountId")) && cleanUid.equals(m.optString("uid")))) {
                        next.put(m);
                    }
                }
                saveCachedEmailsArray(ctx, next);
            }
            return res.toString();
        } catch (Exception e) {
            try { res.put("ok", false); res.put("error", e.getMessage()); } catch (Exception ignored) {}
            return res.toString();
        }
    }

    private static JSONObject findAccountById(Context ctx, String accountId) {
        synchronized (LOCK) {
            JSONArray arr = loadAccountsInternal(ctx);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && accountId.equals(o.optString("id"))) return o;
            }
        }
        return null;
    }

    // ==================== RECURSIVE MIME PARSER ====================
    private static class ParsedBody {
        String plainText = "";
        String safeHtml = "";
    }

    private static ParsedBody parseMimeMessage(byte[] rawBytes) {
        ParsedBody out = new ParsedBody();
        if (rawBytes == null || rawBytes.length == 0) return out;
        String raw = new String(rawBytes, StandardCharsets.ISO_8859_1);
        extractMimePart(raw, out, 0);
        if (out.plainText.isEmpty() && !out.safeHtml.isEmpty()) {
            out.plainText = htmlToReadableText(out.safeHtml);
        }
        if (out.plainText.length() > 12000) out.plainText = out.plainText.substring(0, 12000) + "...";
        if (out.safeHtml.length() > 45000) out.safeHtml = out.safeHtml.substring(0, 45000);
        return out;
    }

    private static void extractMimePart(String rawPart, ParsedBody out, int depth) {
        if (depth > 5 || rawPart == null || rawPart.isEmpty()) return;
        String normalized = rawPart.replace("\r\n", "\n");
        int sep = normalized.indexOf("\n\n");
        if (sep < 0) {
            if (out.plainText.isEmpty()) out.plainText = htmlToReadableText(normalized);
            return;
        }
        Map<String, String> headers = parseHeaders(normalized.substring(0, sep));
        String body = normalized.substring(sep + 2);
        String ct = headers.getOrDefault("content-type", "text/plain; charset=utf-8");
        String ctLow = ct.toLowerCase(Locale.ROOT);
        String cte = headers.getOrDefault("content-transfer-encoding", "").trim().toLowerCase(Locale.ROOT);
        String disp = headers.getOrDefault("content-disposition", "").trim().toLowerCase(Locale.ROOT);

        if (disp.startsWith("attachment")) return;

        if (ctLow.contains("multipart/")) {
            String boundary = extractParam(ct, "boundary");
            if (boundary != null && !boundary.isEmpty()) {
                String delim = "--" + boundary;
                String[] parts = body.split(Pattern.quote(delim));
                for (int i = 1; i < parts.length; i++) {
                    String p = parts[i];
                    if (p.startsWith("--")) break;
                    if (p.startsWith("\n")) p = p.substring(1);
                    extractMimePart(p, out, depth + 1);
                }
                return;
            }
        }

        String csName = extractParam(ct, "charset");
        Charset cs = resolveCharset(csName);
        String decoded = decodeTransferBody(body, cte, cs);

        if (ctLow.contains("text/plain")) {
            String trimmed = decoded.trim();
            if (!trimmed.isEmpty() && trimmed.length() > out.plainText.length()) {
                out.plainText = trimmed;
            }
        } else if (ctLow.contains("text/html")) {
            String sanitized = sanitizeHtml(decoded);
            if (!sanitized.isEmpty() && sanitized.length() > out.safeHtml.length()) {
                out.safeHtml = sanitized;
            }
            if (out.plainText.isEmpty()) {
                out.plainText = htmlToReadableText(decoded);
            }
        }
    }

    private static String extractParam(String headerVal, String paramName) {
        if (headerVal == null) return null;
        Pattern p = Pattern.compile(paramName + "\\s*=\\s*(?:\"([^\"]+)\"|([^;\\s]+))", Pattern.CASE_INSENSITIVE);
        Matcher m = p.matcher(headerVal);
        if (m.find()) {
            return m.group(1) != null ? m.group(1).trim() : m.group(2).trim();
        }
        return null;
    }

    private static Charset resolveCharset(String name) {
        if (name == null || name.trim().isEmpty()) return StandardCharsets.UTF_8;
        String n = name.trim().replace("\"", "");
        if ("utf8".equalsIgnoreCase(n)) return StandardCharsets.UTF_8;
        try {
            if (Charset.isSupported(n)) return Charset.forName(n);
        } catch (Exception ignored) {}
        return StandardCharsets.UTF_8;
    }

    private static String decodeTransferBody(String bodyIso, String cte, Charset cs) {
        try {
            if (cte.contains("base64")) {
                String clean = bodyIso.replaceAll("[^A-Za-z0-9+/=]", "");
                byte[] dec = Base64.decode(clean, Base64.DEFAULT);
                return new String(dec, cs);
            }
            if (cte.contains("quoted-printable")) {
                return decodeQuotedPrintable(bodyIso, cs);
            }
            return new String(bodyIso.getBytes(StandardCharsets.ISO_8859_1), cs);
        } catch (Exception ignored) {
            return bodyIso;
        }
    }

    private static String sanitizeHtml(String html) {
        if (html == null) return "";
        String s = html
                .replaceAll("(?is)<script[^>]*>.*?</script>", "")
                .replaceAll("(?is)<style[^>]*>.*?</style>", "")
                .replaceAll("(?is)<head[^>]*>.*?</head>", "")
                .replaceAll("(?is)<iframe[^>]*>.*?</iframe>", "")
                .replaceAll("(?is)<object[^>]*>.*?</object>", "")
                .replaceAll("(?is)<img[^>]*>", "")
                .replaceAll("(?i)\\son[a-z]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)", "")
                .replaceAll("(?i)javascript:", "");
        return s.trim();
    }

    private static String htmlToReadableText(String html) {
        if (html == null || html.isEmpty()) return "";
        String s = html
                .replaceAll("(?is)<style[^>]*>.*?</style>", " ")
                .replaceAll("(?is)<script[^>]*>.*?</script>", " ")
                .replaceAll("(?is)<head[^>]*>.*?</head>", " ")
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</(p|div|tr|li|h1|h2|h3|h4|h5|h6)>", "\n")
                .replaceAll("(?s)<[^>]+>", " ");
        s = decodeHtmlEntities(s);
        s = s.replaceAll("[ \\t\\x0B\\f\\r]+", " ")
                .replaceAll(" *\\n *", "\n")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
        return s;
    }

    private static String decodeHtmlEntities(String s) {
        String out = s.replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'");
        Pattern numEnt = Pattern.compile("&#(x?[0-9a-fA-F]+);");
        Matcher m = numEnt.matcher(out);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            try {
                String g = m.group(1);
                int cp = g.startsWith("x") || g.startsWith("X") ? Integer.parseInt(g.substring(1), 16) : Integer.parseInt(g);
                m.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(cp))));
            } catch (Exception ignored) {
                m.appendReplacement(sb, " ");
            }
        }
        m.appendTail(sb);
        return sb.toString();
    }

    // ==================== HEADERS & DATE HELPERS ====================
    private static Map<String, String> parseHeaders(String raw) {
        Map<String, String> map = new HashMap<>();
        String[] lines = raw.replace("\r\n", "\n").split("\n");
        String curKey = "";
        for (String ln : lines) {
            if ((ln.startsWith(" ") || ln.startsWith("\t")) && !curKey.isEmpty()) {
                map.put(curKey, map.get(curKey) + " " + ln.trim());
            } else {
                int colon = ln.indexOf(':');
                if (colon > 0) {
                    curKey = ln.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                    map.put(curKey, ln.substring(colon + 1).trim());
                }
            }
        }
        return map;
    }

    private static String decodeMimeWords(String input) {
        if (input == null) return "";
        if (!input.contains("=?")) return input.trim();
        // RFC 2047: collapse linear whitespace between adjacent encoded words
        String pre = ADJACENT_MIME_WS.matcher(input).replaceAll("?==?");
        Matcher m = MIME_WORD.matcher(pre);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String csName = m.group(1);
            String enc = m.group(2).toUpperCase(Locale.ROOT);
            String data = m.group(3);
            String decoded = data;
            try {
                Charset cs = resolveCharset(csName);
                if ("B".equals(enc)) {
                    decoded = new String(Base64.decode(data, Base64.DEFAULT), cs);
                } else {
                    decoded = decodeQuotedPrintable(data.replace('_', ' '), cs);
                }
            } catch (Exception ignored) {}
            m.appendReplacement(sb, Matcher.quoteReplacement(decoded));
        }
        m.appendTail(sb);
        return sb.toString().trim();
    }

    private static String decodeQuotedPrintable(String s, Charset cs) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] raw = s.getBytes(StandardCharsets.ISO_8859_1);
        for (int i = 0; i < raw.length; i++) {
            if (raw[i] == '=' && i + 1 < raw.length) {
                if (raw[i + 1] == '\n') {
                    i += 1;
                    continue;
                }
                if (i + 2 < raw.length && raw[i + 1] == '\r' && raw[i + 2] == '\n') {
                    i += 2;
                    continue;
                }
                if (i + 2 < raw.length) {
                    int hi = Character.digit((char) raw[i + 1], 16);
                    int lo = Character.digit((char) raw[i + 2], 16);
                    if (hi >= 0 && lo >= 0) {
                        bos.write((hi << 4) | lo);
                        i += 2;
                        continue;
                    }
                }
            }
            bos.write(raw[i]);
        }
        return new String(bos.toByteArray(), cs);
    }

    private static long parseEmailDateMs(String raw) {
        if (raw == null || raw.trim().isEmpty()) return 0L;
        // Clean trailing timezone comment like "(UTC)" or "(TRT)"
        String cleaned = raw.replaceAll("\\([^)]*\\)", "").trim().replaceAll("\\s+", " ");
        synchronized (DATE_FORMATS) {
            for (SimpleDateFormat fmt : DATE_FORMATS) {
                try {
                    Date d = fmt.parse(cleaned);
                    if (d != null) return d.getTime();
                } catch (Exception ignored) {}
            }
        }
        return 0L;
    }

    private static String formatShortTrDate(long ts) {
        if (ts <= 0L) return "";
        Calendar now = Calendar.getInstance();
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(ts);
        if (now.get(Calendar.YEAR) == cal.get(Calendar.YEAR)
                && now.get(Calendar.DAY_OF_YEAR) == cal.get(Calendar.DAY_OF_YEAR)) {
            return String.format(Locale.ROOT, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));
        }
        Calendar yest = Calendar.getInstance();
        yest.add(Calendar.DAY_OF_YEAR, -1);
        if (yest.get(Calendar.YEAR) == cal.get(Calendar.YEAR)
                && yest.get(Calendar.DAY_OF_YEAR) == cal.get(Calendar.DAY_OF_YEAR)) {
            return String.format(Locale.ROOT, "Dün %02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));
        }
        String[] months = new String[]{"Oca", "Şub", "Mar", "Nis", "May", "Haz", "Tem", "Ağu", "Eyl", "Eki", "Kas", "Ara"};
        int m = Math.max(0, Math.min(11, cal.get(Calendar.MONTH)));
        return cal.get(Calendar.DAY_OF_MONTH) + " " + months[m] + " " + String.format(Locale.ROOT, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));
    }
}
