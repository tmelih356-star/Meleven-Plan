package com.meleven.m11;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M11 AI Assistant Engine (v25.0 — Pure Java, Zero External Dependencies):
 * - 3-Tier Unbreakable Intelligence:
 *   1) Optional Google Gemini 2.5 Flash (when user sets free Gemini API key)
 *   2) Always-On Free Live LLM (Pollinations OpenAI-compatible chat endpoint, zero API key needed!)
 *   3) Deterministic Native Turkish NLU Fallback (works even offline or if LLM is busy!)
 * - Real Live Web Data Collectors (Zero CORS):
 *   * Live Sports Team Search & Exact Fixture Schedules (ESPN Public Global API — Süper Lig, UEFA, Premier League, La Liga, NBA, etc.)
 *   * Live YouTube Channel Resolver & Unlimited Official Atom Video Feed (videos.xml)
 *   * Live Turkish Google News RSS Search & Event Extraction
 */
public class M11AssistantEngine {

    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36";
    private static final String POLLINATIONS_URL = "https://text.pollinations.ai/openai";
    private static final String GEMINI_URL_PREFIX =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=";

    private static final Map<String, String> TURKISH_TEAM_ALIASES = new HashMap<>();
    static {
        TURKISH_TEAM_ALIASES.put("besiktas", "Besiktas");
        TURKISH_TEAM_ALIASES.put("bjk", "Besiktas");
        TURKISH_TEAM_ALIASES.put("kartal", "Besiktas");
        TURKISH_TEAM_ALIASES.put("galatasaray", "Galatasaray");
        TURKISH_TEAM_ALIASES.put("gs", "Galatasaray");
        TURKISH_TEAM_ALIASES.put("cimbom", "Galatasaray");
        TURKISH_TEAM_ALIASES.put("fenerbahce", "Fenerbahce");
        TURKISH_TEAM_ALIASES.put("fb", "Fenerbahce");
        TURKISH_TEAM_ALIASES.put("fener", "Fenerbahce");
        TURKISH_TEAM_ALIASES.put("trabzonspor", "Trabzonspor");
        TURKISH_TEAM_ALIASES.put("trabzon", "Trabzonspor");
        TURKISH_TEAM_ALIASES.put("ts", "Trabzonspor");
        TURKISH_TEAM_ALIASES.put("basaksehir", "Istanbul Basaksehir");
        TURKISH_TEAM_ALIASES.put("samsunspor", "Samsunspor");
        TURKISH_TEAM_ALIASES.put("goztepe", "Goztepe");
        TURKISH_TEAM_ALIASES.put("eyupspor", "Eyupspor");
        TURKISH_TEAM_ALIASES.put("alanyaspor", "Alanyaspor");
        TURKISH_TEAM_ALIASES.put("antalyaspor", "Antalyaspor");
        TURKISH_TEAM_ALIASES.put("konyaspor", "Konyaspor");
        TURKISH_TEAM_ALIASES.put("kayserispor", "Kayserispor");
        TURKISH_TEAM_ALIASES.put("kasimpasa", "Kasimpasa");
        TURKISH_TEAM_ALIASES.put("rizespor", "Caykur Rizespor");
        TURKISH_TEAM_ALIASES.put("sivasspor", "Sivasspor");
        TURKISH_TEAM_ALIASES.put("gaziantep", "Gaziantep FK");
        TURKISH_TEAM_ALIASES.put("hatayspor", "Hatayspor");
        TURKISH_TEAM_ALIASES.put("adana demirspor", "Adana Demirspor");
        TURKISH_TEAM_ALIASES.put("real madrid", "Real Madrid");
        TURKISH_TEAM_ALIASES.put("barcelona", "Barcelona");
        TURKISH_TEAM_ALIASES.put("barca", "Barcelona");
        TURKISH_TEAM_ALIASES.put("liverpool", "Liverpool");
        TURKISH_TEAM_ALIASES.put("arsenal", "Arsenal");
        TURKISH_TEAM_ALIASES.put("manchester city", "Manchester City");
        TURKISH_TEAM_ALIASES.put("man city", "Manchester City");
        TURKISH_TEAM_ALIASES.put("manchester united", "Manchester United");
        TURKISH_TEAM_ALIASES.put("chelsea", "Chelsea");
        TURKISH_TEAM_ALIASES.put("bayern", "Bayern Munich");
        TURKISH_TEAM_ALIASES.put("psg", "Paris Saint-Germain");
        TURKISH_TEAM_ALIASES.put("inter", "Inter Milan");
        TURKISH_TEAM_ALIASES.put("milan", "AC Milan");
        TURKISH_TEAM_ALIASES.put("juventus", "Juventus");
        TURKISH_TEAM_ALIASES.put("lakers", "Los Angeles Lakers");
        TURKISH_TEAM_ALIASES.put("celtics", "Boston Celtics");
        TURKISH_TEAM_ALIASES.put("warriors", "Golden State Warriors");
    }

    // ==================== MAIN ENTRY POINT ====================
    public static String handleUserPrompt(Context ctx, String userMessage, String contextJson) {
        JSONObject out = new JSONObject();
        try {
            String msg = userMessage != null ? userMessage.trim() : "";
            if (msg.isEmpty()) {
                out.put("ok", false);
                out.put("reply", "Bir şey yaz veya mikrofona konuş — hemen halledeyim!");
                return out.toString();
            }

            JSONObject appCtx = new JSONObject();
            try {
                if (contextJson != null && !contextJson.trim().isEmpty()) {
                    appCtx = new JSONObject(contextJson);
                }
            } catch (Exception ignored) {}

            boolean online = OtaUpdateManager.isOnline(ctx);
            JSONObject decision = null;
            String aiSource = "M11 NLU";

            // 1) Try Real LLM Brain first when online (Gemini 2.5 Flash if key set, else Free Live LLM)
            if (online) {
                String systemPrompt = buildSystemPrompt(ctx, appCtx);
                JSONArray history = appCtx.optJSONArray("history");
                String geminiKey = M11TrackerStore.getGeminiApiKey(ctx);
                String rawLlm = null;
                if (!geminiKey.isEmpty()) {
                    rawLlm = callGeminiJson(geminiKey, systemPrompt, history, msg);
                    if (rawLlm != null) aiSource = "M11 · Gemini 2.5";
                }
                if (rawLlm == null) {
                    rawLlm = callPollinationsJson(systemPrompt, history, msg);
                    if (rawLlm != null) aiSource = "M11 AI · Canlı Web";
                }
                if (rawLlm != null) {
                    decision = parseLlmJson(rawLlm);
                }
            }

            // 2) Unbreakable Turkish NLU Fallback (if offline, timeout, or LLM returned invalid JSON)
            if (decision == null) {
                decision = runDeterministicTurkishNlu(ctx, msg);
                aiSource = online ? "M11 Akıllı Motor" : "M11 Çevrimdışı";
            }

            // 3) Safety Override: if user clearly asked for team matches or YouTube channel but LLM forgot the tool, enforce it!
            decision = enforceObviousLiveToolIfMissed(msg, decision);

            // 4) Execute Live Web Tools & Assemble Real Plans / Trackers / Cards
            String tool = decision.optString("tool", "NONE").toUpperCase(Locale.ROOT).trim();
            String toolQuery = decision.optString("toolQuery", "").trim();
            int minsBefore = decision.optInt("minutesBefore", 15);
            if (minsBefore < 0 || minsBefore > 180) minsBefore = 15;

            JSONArray plansToAdd = sanitizePlansArray(decision.optJSONArray("plansToAdd"));
            JSONArray links = new JSONArray();
            String reply = decision.optString("reply", "").trim();

            if ("TRACK_TEAM".equals(tool) && !toolQuery.isEmpty()) {
                if (!online) {
                    reply = "📵 Maç fikstürünü internetten çekebilmem için internete bağlı olman gerekir. Bağlanınca tekrar söyle, hemen ekleyeyim!";
                } else {
                    JSONObject teamRes = executeTrackTeam(ctx, toolQuery, minsBefore);
                    if (teamRes.optBoolean("ok")) {
                        JSONArray matchPlans = teamRes.optJSONArray("plans");
                        if (matchPlans != null) {
                            for (int i = 0; i < matchPlans.length(); i++) {
                                plansToAdd.put(matchPlans.optJSONObject(i));
                            }
                        }
                        reply = teamRes.optString("summary", reply);
                    } else {
                        // Fallback to live Turkish news search if team not found in ESPN
                        JSONObject newsFallback = executeTrackTopic(ctx, toolQuery + " maçı", true);
                        reply = teamRes.optString("error", "") + "\n\n" + newsFallback.optString("summary", "");
                        links = newsFallback.optJSONArray("links") != null ? newsFallback.optJSONArray("links") : links;
                    }
                }
            } else if ("TRACK_YOUTUBE".equals(tool) && !toolQuery.isEmpty()) {
                if (!online) {
                    reply = "📵 YouTube kanalını bulup takip başlatmak için internet bağlantısı gerekir.";
                } else {
                    JSONObject ytRes = executeTrackYouTube(ctx, toolQuery);
                    reply = ytRes.optString("summary", reply);
                    if (ytRes.optJSONArray("links") != null) links = ytRes.optJSONArray("links");
                }
            } else if ("TRACK_TOPIC".equals(tool) && !toolQuery.isEmpty()) {
                if (!online) {
                    reply = "📵 Web'den canlı takip başlatmak için internet bağlantısı gerekir.";
                } else {
                    JSONObject topicRes = executeTrackTopic(ctx, toolQuery, true);
                    reply = topicRes.optString("summary", reply);
                    if (topicRes.optJSONArray("links") != null) links = topicRes.optJSONArray("links");
                }
            } else if ("GET_AGENDA".equals(tool) || "TRACK_AGENDA".equals(tool)) {
                if (!online) {
                    reply = "📵 Canlı Türkiye gündemini çekebilmem için internet bağlantısı gerekir.";
                } else {
                    boolean saveTrk = "TRACK_AGENDA".equals(tool);
                    JSONObject agRes = executeAgendaBriefing(ctx, msg, toolQuery.isEmpty() ? msg : toolQuery, saveTrk);
                    reply = agRes.optString("summary", reply);
                    if (agRes.optJSONArray("links") != null) links = agRes.optJSONArray("links");
                }
            } else if ("WEB_SEARCH".equals(tool) && !toolQuery.isEmpty()) {
                if (!online) {
                    reply = "📵 Canlı web araması için internet bağlantısı gerekir; çevrimdışıyken normal plan ve hatırlatma ekleyebilirsin!";
                } else {
                    JSONObject searchRes = executeWebSearchWithSynthesis(ctx, msg, toolQuery);
                    reply = searchRes.optString("summary", reply);
                    if (searchRes.optJSONArray("links") != null) links = searchRes.optJSONArray("links");
                    JSONArray extractedPlans = sanitizePlansArray(searchRes.optJSONArray("plansToAdd"));
                    for (int i = 0; i < extractedPlans.length(); i++) {
                        plansToAdd.put(extractedPlans.optJSONObject(i));
                    }
                }
            } else if ("REMOVE_TRACKER".equals(tool) && !toolQuery.isEmpty()) {
                boolean removed = M11TrackerStore.removeTracker(ctx, toolQuery);
                reply = removed
                        ? ("🗑️ \"" + toolQuery + "\" takibi kaldırıldı.")
                        : ("⚠️ \"" + toolQuery + "\" adında aktif bir takip bulunamadı.");
            } else if ("LIST_TRACKERS".equals(tool)) {
                JSONArray trks = M11TrackerStore.getTrackers(ctx);
                if (trks.length() == 0) {
                    reply = "Şu an aktif seri/takip kaydın yok. Mesela \"Beşiktaş'ın maçlarını hatırlat\" veya \"Barış Özcan YouTube kanalını takip et\" diyebilirsin!";
                } else {
                    StringBuilder sb = new StringBuilder("📡 Aktif M11 Takiplerin (").append(trks.length()).append("):\n");
                    for (int i = 0; i < trks.length(); i++) {
                        JSONObject t = trks.optJSONObject(i);
                        if (t == null) continue;
                        String ico = "team".equals(t.optString("type")) ? "⚽"
                                : ("youtube".equals(t.optString("type")) ? "📺"
                                : ("agenda".equals(t.optString("type")) ? "🗞️" : "📰"));
                        sb.append("• ").append(ico).append(" ").append(t.optString("name")).append("\n");
                    }
                    reply = sb.toString().trim();
                }
            }

            if (reply.isEmpty()) {
                if (plansToAdd.length() > 0) {
                    reply = "✅ " + plansToAdd.length() + " hatırlatma planlarına eklendi ve alarmları kuruldu!";
                } else {
                    reply = "Anladım! Benden bir plan eklememi, takım maçlarını takip etmemi, YouTube kanalı izlememi veya web'den tarih bulmamı isteyebilirsin.";
                }
            }

            out.put("ok", true);
            out.put("reply", reply);
            out.put("aiSource", aiSource);
            out.put("plansToAdd", plansToAdd);
            out.put("links", links);
            out.put("trackers", M11TrackerStore.getTrackers(ctx));
        } catch (Exception e) {
            try {
                out.put("ok", false);
                out.put("reply", "⚠️ M11 geçici bir sorunla karşılaştı: " + e.getMessage());
                out.put("plansToAdd", new JSONArray());
                out.put("trackers", M11TrackerStore.getTrackers(ctx));
            } catch (Exception ignored) {}
        }
        return out.toString();
    }

    // ==================== SYSTEM PROMPT (TURKISH AGENTIC TOOL-CALLER) ====================
    private static String buildSystemPrompt(Context ctx, JSONObject appCtx) {
        Calendar now = Calendar.getInstance();
        String[] trDays = {"Pazar", "Pazartesi", "Salı", "Çarşamba", "Perşembe", "Cuma", "Cumartesi"};
        String todayIso = fmtDate(now);
        String nowHm = fmtHm(now);
        String dayName = trDays[now.get(Calendar.DAY_OF_WEEK) - 1];

        Calendar tom = (Calendar) now.clone();
        tom.add(Calendar.DAY_OF_YEAR, 1);
        String tomIso = fmtDate(tom);

        String plansSummary = appCtx.optString("plansSummary", "Yok");
        String trackersSummary = buildTrackersCompactText(ctx);
        int unreadMails = appCtx.optInt("unreadMails", 0);

        return "Sen Meleven Plan uygulamasının son derece zeki, samimi ve pratik Türkçe yapay zeka asistanı M11'sin.\n"
                + "Şu anki yerel tarih/saat: " + todayIso + " (" + dayName + ") saat " + nowHm + ". Yarın: " + tomIso + ".\n"
                + "Kullanıcının mevcut plan özeti: " + plansSummary + "\n"
                + "Kullanıcının aktif canlı takipleri: " + trackersSummary + "\n"
                + "Okunmamış e-posta sayısı: " + unreadMails + "\n\n"
                + "SADECE geçerli bir JSON objesi döndür (markdown/kod bloğu ekleme). Şema:\n"
                + "{\n"
                + "  \"reply\": \"Kullanıcıya net, doğal, kısa Türkçe yanıt\",\n"
                + "  \"tool\": \"NONE | GET_AGENDA | TRACK_AGENDA | TRACK_TEAM | TRACK_YOUTUBE | TRACK_TOPIC | WEB_SEARCH | REMOVE_TRACKER | LIST_TRACKERS\",\n"
                + "  \"toolQuery\": \"Aranacak takım adı, YouTube kanal adı, gündem kategorisi (genel/ekonomi/spor/teknoloji/dunya/eglence/bilim), konu veya silinecek takip adı\",\n"
                + "  \"minutesBefore\": 15,\n"
                + "  \"plansToAdd\": [\n"
                + "    {\"title\": \"Plan başlığı\", \"note\": \"Kısa detay\", \"date\": \"YYYY-MM-DD\", \"times\": [\"HH:MM\"], \"repeat\": \"once|daily|weekdays|custom\", \"weekdays\": [1,3,5], \"cat\": \"personal|urgent|work|shop|habit|note\"}\n"
                + "  ]\n"
                + "}\n\n"
                + "KURALLAR:\n"
                + "1. Kullanıcı bir spor takımının maçlarını hatırlatmanı/takip etmeni isterse (örn. 'Beşiktaşın maçlarını hatırlat', 'Fener maçları', 'Real Madrid fikstür'): tool='TRACK_TEAM', toolQuery='Takım Adı' (örn 'Beşiktaş'). minutesBefore=15 (kullanıcı farklı dakika söylerse onu yaz). plansToAdd=[] bırak, gerçek maç saatlerini canlı araç ekleyecek.\n"
                + "2. Kullanıcı bir YouTube kanalını / yayıncıyı takip etmeni veya yeni videolarını hatırlatmanı isterse (örn. 'Daha 17 youtube kanalındaki gelişmeleri hatırlat', 'Barış Özcan video atınca haber ver'): tool='TRACK_YOUTUBE', toolQuery='Sadece Kanal Adı' (örn 'Daha 17' veya 'Barış Özcan').\n"
                + "3. Kullanıcı bir dizi, oyun, kripto, sınav veya konudaki yeni gelişmeleri sürekli takip etmeni isterse: tool='TRACK_TOPIC', toolQuery='Konu'.\n"
                + "4. Kullanıcı Türkiye/dünya gündemini sorarsa ('gündemde ne var', 'bugün ne oldu', 'son dakika', 'ekonomi/spor/teknoloji gündemi'): tool='GET_AGENDA', toolQuery='genel' (veya ilgili kategori). Eğer 'gündemi takip et / son dakikaları bildir' derse tool='TRACK_AGENDA' yap!\n"
                + "5. Kullanıcı güncel özel bir web bilgisi veya internetten tarih bulup hatırlatma eklemeni isterse (örn. 'YKS ne zaman bul hatırlat', 'şampiyonlar ligi finali ne zaman'): tool='WEB_SEARCH', toolQuery='Arama sorgusu'.\n"
                + "6. Kullanıcı doğrudan hatırlatma / plan söylerse (örn. 'yarın saat 9da ilaç iç', 'her gün 08:00 ve 20:00 su iç', '15 dk sonra fırını kapat', 'cuma 14:30 toplantı'): tool='NONE' yap ve plansToAdd dizisini KESİN tarih/saatle doldur! (weekdays: 0=Pazar, 1=Pzt..6=Cmt).\n"
                + "7. Kullanıcı bir takibi silmek isterse tool='REMOVE_TRACKER', aktif takipleri sorarsa tool='LIST_TRACKERS'.\n"
                + "8. Türkçe yazım hatalarını (örn. 'beşiktas', 'hatırlar', 'gundem', 'yarin', 'aksam') akıllıca anla ve her zaman net Türkçe cevap ver.";
    }

    private static String buildTrackersCompactText(Context ctx) {
        JSONArray arr = M11TrackerStore.getTrackers(ctx);
        if (arr.length() == 0) return "Yok";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(8, arr.length()); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(o.optString("type")).append(":").append(o.optString("name"));
        }
        return sb.toString();
    }

    // ==================== LLM CALLERS (GEMINI 2.5 FLASH + FREE POLLINATIONS) ====================
    private static String callGeminiJson(String apiKey, String systemPrompt, JSONArray history, String userMsg) {
        HttpURLConnection c = null;
        try {
            JSONObject body = new JSONObject();
            JSONObject sysInstr = new JSONObject();
            JSONArray sysParts = new JSONArray();
            sysParts.put(new JSONObject().put("text", systemPrompt));
            sysInstr.put("parts", sysParts);
            body.put("systemInstruction", sysInstr);

            JSONArray contents = new JSONArray();
            if (history != null) {
                int start = Math.max(0, history.length() - 6);
                for (int i = start; i < history.length(); i++) {
                    JSONObject h = history.optJSONObject(i);
                    if (h == null) continue;
                    String role = "user".equals(h.optString("role")) ? "user" : "model";
                    String txt = h.optString("text", "").trim();
                    if (txt.isEmpty()) continue;
                    JSONObject turn = new JSONObject();
                    turn.put("role", role);
                    turn.put("parts", new JSONArray().put(new JSONObject().put("text", txt.length() > 350 ? txt.substring(0, 350) : txt)));
                    contents.put(turn);
                }
            }
            contents.put(new JSONObject()
                    .put("role", "user")
                    .put("parts", new JSONArray().put(new JSONObject().put("text", userMsg))));
            body.put("contents", contents);

            JSONObject genCfg = new JSONObject();
            genCfg.put("temperature", 0.25);
            genCfg.put("responseMimeType", "application/json");
            body.put("generationConfig", genCfg);

            c = (HttpURLConnection) new URL(GEMINI_URL_PREFIX + URLEncoder.encode(apiKey, "UTF-8")).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(10000);
            c.setReadTimeout(18000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (c.getResponseCode() != 200) return null;
            String resp = readStream(c.getInputStream());
            JSONObject j = new JSONObject(resp);
            return j.getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0)
                    .optString("text", null);
        } catch (Exception ignored) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String callPollinationsJson(String systemPrompt, JSONArray history, String userMsg) {
        HttpURLConnection c = null;
        try {
            JSONObject body = new JSONObject();
            body.put("model", "openai");
            body.put("temperature", 0.2);

            JSONArray msgs = new JSONArray();
            msgs.put(new JSONObject().put("role", "system").put("content", systemPrompt));
            if (history != null) {
                int start = Math.max(0, history.length() - 6);
                for (int i = start; i < history.length(); i++) {
                    JSONObject h = history.optJSONObject(i);
                    if (h == null) continue;
                    String role = "user".equals(h.optString("role")) ? "user" : "assistant";
                    String txt = h.optString("text", "").trim();
                    if (txt.isEmpty()) continue;
                    msgs.put(new JSONObject().put("role", role).put("content", txt.length() > 350 ? txt.substring(0, 350) : txt));
                }
            }
            msgs.put(new JSONObject().put("role", "user").put("content", userMsg));
            body.put("messages", msgs);

            c = (HttpURLConnection) new URL(POLLINATIONS_URL).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(9000);
            c.setReadTimeout(16000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            c.setRequestProperty("User-Agent", "MelevenPlan/25.0");
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (c.getResponseCode() != 200) return null;
            String resp = readStream(c.getInputStream());
            JSONObject j = new JSONObject(resp);
            return j.getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message").optString("content", null);
        } catch (Exception ignored) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static JSONObject parseLlmJson(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        String clean = raw.trim();
        if (clean.startsWith("```")) {
            clean = clean.replaceFirst("^```[a-zA-Z]*\\s*", "").replaceFirst("\\s*```$", "").trim();
        }
        int start = clean.indexOf('{');
        int end = clean.lastIndexOf('}');
        if (start >= 0 && end > start) {
            try {
                return new JSONObject(clean.substring(start, end + 1));
            } catch (Exception ignored) {}
        }
        // If LLM replied in plain prose instead of JSON, wrap cleanly
        try {
            JSONObject fallback = new JSONObject();
            fallback.put("reply", clean);
            fallback.put("tool", "NONE");
            fallback.put("plansToAdd", new JSONArray());
            return fallback;
        } catch (Exception ignored) {
            return null;
        }
    }

    // ==================== TOOL 1: LIVE SPORTS TEAM FIXTURES (ESPN GLOBAL API) ====================
    public static JSONObject executeTrackTeam(Context ctx, String rawTeamQuery, int minutesBefore) {
        JSONObject res = new JSONObject();
        try {
            String searchName = normalizeTeamSearchQuery(rawTeamQuery);
            String searchUrl = "https://site.web.api.espn.com/apis/common/v3/search?query="
                    + URLEncoder.encode(searchName, "UTF-8") + "&limit=6&type=team";
            JSONObject sj = new JSONObject(httpGet(searchUrl, 10000));
            JSONArray items = sj.optJSONArray("items");
            JSONObject chosen = null;

            if (items != null && items.length() > 0) {
                // Prefer top-flight men's pro soccer/basketball league over reserve/women/college
                for (int i = 0; i < items.length(); i++) {
                    JSONObject it = items.optJSONObject(i);
                    if (it == null) continue;
                    String lg = it.optString("league", "").toLowerCase(Locale.ROOT);
                    if (lg.endsWith(".1") || lg.equals("nba") || lg.equals("uefa.champions") || lg.equals("tur.1")) {
                        chosen = it;
                        break;
                    }
                }
                if (chosen == null) chosen = items.optJSONObject(0);
            }

            if (chosen == null) {
                res.put("ok", false);
                res.put("error", "⚠️ \"" + rawTeamQuery + "\" takımı canlı fikstür veritabanında bulunamadı.");
                return res;
            }

            String teamId = chosen.optString("id", "");
            String teamName = chosen.optString("displayName", rawTeamQuery);
            String sport = chosen.optString("sport", "soccer");
            String league = chosen.optString("league", "tur.1");

            JSONArray fixtures = fetchUpcomingFixtures(sport, league, teamId);
            JSONArray plans = new JSONArray();
            JSONArray addedKeys = new JSONArray();
            long nowMs = System.currentTimeMillis();

            StringBuilder lines = new StringBuilder();
            int limit = Math.min(6, fixtures.length());
            for (int i = 0; i < limit; i++) {
                JSONObject fx = fixtures.optJSONObject(i);
                if (fx == null) continue;
                long kickoffMs = fx.optLong("kickoffMs", 0L);
                if (kickoffMs <= nowMs) continue;

                long remindMs = kickoffMs - (minutesBefore * 60_000L);
                if (remindMs <= nowMs + 60_000L) remindMs = kickoffMs;

                Calendar calKick = Calendar.getInstance();
                calKick.setTimeInMillis(kickoffMs);
                Calendar calRem = Calendar.getInstance();
                calRem.setTimeInMillis(remindMs);

                String dateIso = fmtDate(calRem);
                String remHm = fmtHm(calRem);
                String kickHm = fmtHm(calKick);
                String matchTitle = fx.optString("title", teamName + " Maçı");
                String fxId = fx.optString("id", dateIso + "_" + kickHm);
                String srcKey = "m11_match_" + teamId + "_" + fxId;

                JSONObject plan = new JSONObject();
                plan.put("sourceKey", srcKey);
                plan.put("title", "⚽ " + matchTitle);
                plan.put("note", "Maç saati: " + kickHm + (minutesBefore > 0 ? (" (" + minutesBefore + " dk önce alarm)") : "") + " · M11 Canlı Takip");
                plan.put("date", dateIso);
                plan.put("times", new JSONArray().put(remHm));
                plan.put("repeat", "once");
                plan.put("cat", "urgent");
                plan.put("sendToWatch", true);
                plans.put(plan);
                addedKeys.put(srcKey);

                lines.append("• ").append(fmtPrettyDate(calKick)).append(" ").append(kickHm)
                        .append(" — ").append(matchTitle).append("\n");
            }

            JSONObject tracker = new JSONObject();
            tracker.put("type", "team");
            tracker.put("name", teamName);
            tracker.put("query", rawTeamQuery);
            tracker.put("externalId", teamId);
            tracker.put("sport", sport);
            tracker.put("league", league);
            tracker.put("minutesBefore", minutesBefore);
            tracker.put("addedKeys", addedKeys);
            tracker.put("lastCheckedMs", System.currentTimeMillis());
            tracker.put("lastTitle", plans.length() > 0 ? plans.getJSONObject(0).optString("title") : "Yaklaşan maç bekleniyor");
            M11TrackerStore.upsertTracker(ctx, tracker);

            String summary;
            if (plans.length() > 0) {
                summary = "⚽ " + teamName + " canlı fikstürü bulundu ve " + plans.length()
                        + " yaklaşan maç planlarına otomatik eklendi"
                        + (minutesBefore > 0 ? (" (maçtan " + minutesBefore + " dk önce telefon + saat alarmlı)") : "")
                        + ":\n\n" + lines.toString().trim()
                        + "\n\n📡 Sürekli takip açıldı — yeni maçlar açıklandıkça M11 otomatik ekleyecek!";
            } else {
                summary = "📡 " + teamName + " takibe alındı! Şu an takvimde yeni maç görünmüyor; fikstür açıklanınca M11 otomatik planlayıp haber verecek.";
            }

            res.put("ok", true);
            res.put("teamName", teamName);
            res.put("plans", plans);
            res.put("summary", summary);
        } catch (Exception e) {
            try {
                res.put("ok", false);
                res.put("error", "⚠️ Fikstür çekilemedi: " + e.getMessage());
            } catch (Exception ignored) {}
        }
        return res;
    }

    public static JSONArray fetchUpcomingFixtures(String sport, String league, String teamId) {
        JSONArray out = new JSONArray();
        try {
            String base = "https://site.api.espn.com/apis/site/v2/sports/" + sport + "/" + league + "/teams/" + teamId + "/schedule";
            String raw;
            if ("soccer".equalsIgnoreCase(sport)) {
                raw = httpGet(base + "?fixture=true", 10000);
            } else {
                raw = httpGet(base, 10000);
            }
            JSONObject j = new JSONObject(raw);
            JSONArray evs = j.optJSONArray("events");
            if ((evs == null || evs.length() == 0) && "soccer".equalsIgnoreCase(sport)) {
                j = new JSONObject(httpGet(base, 10000));
                evs = j.optJSONArray("events");
            }
            if (evs == null) return out;
            long now = System.currentTimeMillis();
            for (int i = 0; i < evs.length(); i++) {
                JSONObject ev = evs.optJSONObject(i);
                if (ev == null) continue;
                long ms = parseIsoUtcMillis(ev.optString("date", ""));
                if (ms <= now) continue;
                String name = ev.optString("name", "").replace(" at ", " - ").replace(" vs ", " - ");
                JSONObject fx = new JSONObject();
                fx.put("id", ev.optString("id", String.valueOf(ms)));
                fx.put("title", name);
                fx.put("kickoffMs", ms);
                out.put(fx);
            }
        } catch (Exception ignored) {}
        return out;
    }

    // ==================== TOOL 2: LIVE YOUTUBE CHANNEL TRACKER (OFFICIAL ATOM FEED) ====================
    public static JSONObject executeTrackYouTube(Context ctx, String rawChannelQuery) {
        JSONObject res = new JSONObject();
        try {
            String cleanQ = cleanYouTubeQuery(rawChannelQuery);
            String channelId = "";
            String channelTitle = cleanQ;

            // Direct channel UC ID or @handle URL support
            Matcher ucM = Pattern.compile("(UC[a-zA-Z0-9_-]{22})").matcher(cleanQ);
            if (ucM.find()) {
                channelId = ucM.group(1);
            } else if (cleanQ.startsWith("@")) {
                String html = httpGet("https://www.youtube.com/" + URLEncoder.encode(cleanQ, "UTF-8"), 10000);
                Matcher mId = Pattern.compile("\"channelId\":\"(UC[a-zA-Z0-9_-]{22})\"").matcher(html);
                if (mId.find()) channelId = mId.group(1);
                Matcher mNm = Pattern.compile("<meta property=\"og:title\" content=\"([^\"]+)\"").matcher(html);
                if (mNm.find()) channelTitle = unescapeXml(mNm.group(1));
            }

            if (channelId.isEmpty()) {
                String searchUrl = "https://www.youtube.com/results?search_query="
                        + URLEncoder.encode(cleanQ, "UTF-8") + "&sp=EgIQAg%253D%253D";
                String html = httpGet(searchUrl, 12000);
                Matcher mPair = Pattern.compile("\"channelId\":\"(UC[a-zA-Z0-9_-]{22})\",\"title\":\\{\"simpleText\":\"([^\"]+)\"").matcher(html);
                if (mPair.find()) {
                    channelId = mPair.group(1);
                    channelTitle = unescapeJsonString(mPair.group(2));
                } else {
                    Matcher mAny = Pattern.compile("\"channelId\":\"(UC[a-zA-Z0-9_-]{22})\"").matcher(html);
                    if (mAny.find()) channelId = mAny.group(1);
                }
            }

            if (channelId.isEmpty()) {
                res.put("ok", false);
                res.put("summary", "⚠️ \"" + cleanQ + "\" YouTube kanalı bulunamadı. Kanalın tam adını veya @kullanıcıadını yazabilir misin?");
                return res;
            }

            JSONArray videos = fetchYouTubeAtomVideos(channelId);
            String feedAuthor = "";
            if (videos.length() > 0) {
                feedAuthor = videos.getJSONObject(0).optString("author", "");
                if (!feedAuthor.isEmpty()) channelTitle = feedAuthor;
            }

            String latestVidId = videos.length() > 0 ? videos.getJSONObject(0).optString("videoId", "") : "";
            String latestTitle = videos.length() > 0 ? videos.getJSONObject(0).optString("title", "") : "";

            JSONObject tracker = new JSONObject();
            tracker.put("type", "youtube");
            tracker.put("name", channelTitle);
            tracker.put("query", cleanQ);
            tracker.put("externalId", channelId);
            tracker.put("lastSeenId", latestVidId);
            tracker.put("lastTitle", latestTitle);
            tracker.put("lastCheckedMs", System.currentTimeMillis());
            M11TrackerStore.upsertTracker(ctx, tracker);

            JSONArray links = new JSONArray();
            StringBuilder sb = new StringBuilder();
            sb.append("📺 ").append(channelTitle).append(" YouTube kanalı canlı takibe alındı!\n");
            sb.append("Yeni video veya canlı yayın düştüğü anda telefonuna ve akıllı saatine otomatik bildirim göndereceğim.\n");

            if (videos.length() > 0) {
                sb.append("\nSon videoları:\n");
                int lim = Math.min(3, videos.length());
                for (int i = 0; i < lim; i++) {
                    JSONObject v = videos.getJSONObject(i);
                    String vt = v.optString("title");
                    String vl = v.optString("url");
                    sb.append("• ").append(vt).append("\n");
                    links.put(new JSONObject().put("label", "▶ " + vt).put("url", vl));
                }
            }

            res.put("ok", true);
            res.put("channelName", channelTitle);
            res.put("links", links);
            res.put("summary", sb.toString().trim());
        } catch (Exception e) {
            try {
                res.put("ok", false);
                res.put("summary", "⚠️ YouTube kanalı kontrol edilirken hata oldu: " + e.getMessage());
            } catch (Exception ignored) {}
        }
        return res;
    }

    public static JSONArray fetchYouTubeAtomVideos(String channelId) {
        JSONArray out = new JSONArray();
        try {
            String xml = httpGet("https://www.youtube.com/feeds/videos.xml?channel_id=" + URLEncoder.encode(channelId, "UTF-8"), 10000);
            String author = "";
            Matcher ma = Pattern.compile("<author>\\s*<name>([^<]+)</name>").matcher(xml);
            if (ma.find()) author = unescapeXml(ma.group(1));

            Matcher m = Pattern.compile(
                    "<entry>.*?<yt:videoId>([^<]+)</yt:videoId>.*?<title>([^<]+)</title>.*?<published>([^<]+)</published>.*?</entry>",
                    Pattern.DOTALL
            ).matcher(xml);
            while (m.find() && out.length() < 8) {
                String vid = m.group(1).trim();
                String title = unescapeXml(m.group(2).trim());
                String pub = m.group(3).trim();
                JSONObject v = new JSONObject();
                v.put("videoId", vid);
                v.put("title", title);
                v.put("published", pub);
                v.put("author", author);
                v.put("url", "https://www.youtube.com/watch?v=" + vid);
                out.put(v);
            }
        } catch (Exception ignored) {}
        return out;
    }

    // ==================== TOOL 3: LIVE WEB / NEWS TOPIC TRACKER & SEARCH ====================
    public static JSONObject executeTrackTopic(Context ctx, String query, boolean saveTracker) {
        JSONObject res = new JSONObject();
        try {
            JSONArray news = fetchGoogleNewsTr(query, 5);
            String latestKey = news.length() > 0 ? news.getJSONObject(0).optString("title", "") : "";

            if (saveTracker) {
                JSONObject tracker = new JSONObject();
                tracker.put("type", "topic");
                tracker.put("name", query);
                tracker.put("query", query);
                tracker.put("externalId", "topic_" + Math.abs(query.toLowerCase(Locale.ROOT).hashCode()));
                tracker.put("lastSeenId", latestKey);
                tracker.put("lastTitle", latestKey);
                tracker.put("lastCheckedMs", System.currentTimeMillis());
                M11TrackerStore.upsertTracker(ctx, tracker);
            }

            JSONArray links = new JSONArray();
            StringBuilder sb = new StringBuilder();
            if (saveTracker) {
                sb.append("📡 \"").append(query).append("\" canlı takibe alındı! Yeni gelişme oldukça bildirim göndereceğim.\n");
            }
            if (news.length() > 0) {
                sb.append("\nSon gelişmeler:\n");
                for (int i = 0; i < Math.min(4, news.length()); i++) {
                    JSONObject n = news.getJSONObject(i);
                    String t = n.optString("title");
                    String u = n.optString("url");
                    sb.append("• ").append(t).append("\n");
                    if (!u.isEmpty()) links.put(new JSONObject().put("label", "📰 " + t).put("url", u));
                }
            } else {
                sb.append("Şu an yeni haber görünmüyor — gelişme düştüğünde bildireceğim.");
            }
            res.put("ok", true);
            res.put("links", links);
            res.put("summary", sb.toString().trim());
        } catch (Exception e) {
            try {
                res.put("ok", false);
                res.put("summary", "⚠️ Web araması yapılamadı: " + e.getMessage());
            } catch (Exception ignored) {}
        }
        return res;
    }

    private static JSONObject executeWebSearchWithSynthesis(Context ctx, String originalUserMsg, String query) {
        JSONObject out = new JSONObject();
        try {
            JSONArray news = fetchGoogleNewsTr(query, 6);
            JSONArray links = new JSONArray();
            StringBuilder ctxNews = new StringBuilder();
            for (int i = 0; i < news.length(); i++) {
                JSONObject n = news.getJSONObject(i);
                String t = n.optString("title");
                String d = n.optString("pubDate");
                String u = n.optString("url");
                ctxNews.append("- [").append(d).append("] ").append(t).append("\n");
                if (i < 4 && !u.isEmpty()) {
                    links.put(new JSONObject().put("label", "🌐 " + t).put("url", u));
                }
            }

            if (news.length() == 0) {
                out.put("summary", "🌐 \"" + query + "\" için güncel bir web sonucu bulunamadı.");
                out.put("links", links);
                out.put("plansToAdd", new JSONArray());
                return out;
            }

            // Synthesize grounded answer + extract any requested reminder date via LLM!
            Calendar now = Calendar.getInstance();
            String synthSys = "Sen M11 asistanısın. Bugünün tarihi: " + fmtDate(now) + " saat " + fmtHm(now) + ".\n"
                    + "Aşağıdaki CANLI WEB SONUÇLARINA göre kullanıcının sorusunu net, kısa Türkçe cevapla.\n"
                    + "Eğer kullanıcı hatırlatma/plan eklemeni istediyse ve sonuçlarda net bir tarih/saat geçiyorsa plansToAdd dizisine ekle, yoksa plansToAdd=[] bırak.\n"
                    + "SADECE JSON döndür: {\"reply\":\"...\",\"plansToAdd\":[{\"title\":\"...\",\"note\":\"...\",\"date\":\"YYYY-MM-DD\",\"times\":[\"HH:MM\"],\"repeat\":\"once\",\"cat\":\"personal\"}]}\n\n"
                    + "WEB SONUÇLARI:\n" + ctxNews;

            String geminiKey = M11TrackerStore.getGeminiApiKey(ctx);
            String raw = !geminiKey.isEmpty()
                    ? callGeminiJson(geminiKey, synthSys, null, originalUserMsg)
                    : callPollinationsJson(synthSys, null, originalUserMsg);

            JSONObject parsed = parseLlmJson(raw);
            if (parsed != null && !parsed.optString("reply", "").trim().isEmpty()) {
                out.put("summary", parsed.optString("reply").trim());
                out.put("plansToAdd", sanitizePlansArray(parsed.optJSONArray("plansToAdd")));
            } else {
                StringBuilder fb = new StringBuilder("🌐 \"" + query + "\" için güncel sonuçlar:\n\n");
                for (int i = 0; i < Math.min(4, news.length()); i++) {
                    fb.append("• ").append(news.getJSONObject(i).optString("title")).append("\n");
                }
                out.put("summary", fb.toString().trim());
                out.put("plansToAdd", new JSONArray());
            }
            out.put("links", links);
        } catch (Exception e) {
            try {
                out.put("summary", "⚠️ Web bilgisi okunamadı: " + e.getMessage());
                out.put("links", new JSONArray());
                out.put("plansToAdd", new JSONArray());
            } catch (Exception ignored) {}
        }
        return out;
    }

    // ==================== TOOL 4: LIVE TURKEY AGENDA BRIEFING & BREAKING NEWS TRACKER ====================
    private static String detectAgendaCategory(String raw) {
        String low = foldTr(raw);
        if (low.contains("ekonomi") || low.contains("borsa") || low.contains("dolar") || low.contains("altin") || low.contains("finans")) return "ekonomi";
        if (low.contains("spor") || low.contains("futbol") || low.contains("basketbol") || low.contains("super lig")) return "spor";
        if (low.contains("teknoloji") || low.contains("yapay zeka") || low.contains("oyun") || low.contains("bilisim")) return "teknoloji";
        if (low.contains("dunya") || low.contains("dis haber")) return "dunya";
        if (low.contains("magazin") || low.contains("eglence") || low.contains("sinema") || low.contains("dizi")) return "eglence";
        if (low.contains("bilim") || low.contains("uzay")) return "bilim";
        return "genel";
    }

    private static String agendaCategoryLabel(String cat) {
        if ("ekonomi".equals(cat)) return "Ekonomi Gündemi";
        if ("spor".equals(cat)) return "Spor Gündemi";
        if ("teknoloji".equals(cat)) return "Teknoloji Gündemi";
        if ("dunya".equals(cat)) return "Dünya Gündemi";
        if ("eglence".equals(cat)) return "Eğlence & Kültür";
        if ("bilim".equals(cat)) return "Bilim Gündemi";
        return "Türkiye Gündemi";
    }

    public static JSONArray fetchTurkeyAgendaRss(String category, int limit) {
        String url;
        if ("ekonomi".equals(category)) {
            url = "https://news.google.com/rss/headlines/section/topic/BUSINESS?hl=tr&gl=TR&ceid=TR:tr";
        } else if ("spor".equals(category)) {
            url = "https://news.google.com/rss/headlines/section/topic/SPORTS?hl=tr&gl=TR&ceid=TR:tr";
        } else if ("teknoloji".equals(category)) {
            url = "https://news.google.com/rss/headlines/section/topic/TECHNOLOGY?hl=tr&gl=TR&ceid=TR:tr";
        } else if ("dunya".equals(category)) {
            url = "https://news.google.com/rss/headlines/section/topic/WORLD?hl=tr&gl=TR&ceid=TR:tr";
        } else if ("eglence".equals(category)) {
            url = "https://news.google.com/rss/headlines/section/topic/ENTERTAINMENT?hl=tr&gl=TR&ceid=TR:tr";
        } else if ("bilim".equals(category)) {
            url = "https://news.google.com/rss/headlines/section/topic/SCIENCE?hl=tr&gl=TR&ceid=TR:tr";
        } else {
            url = "https://news.google.com/rss?hl=tr&gl=TR&ceid=TR:tr";
        }
        return parseGoogleNewsRssUrl(url, limit);
    }

    public static JSONObject executeAgendaBriefing(Context ctx, String originalMsg, String rawCategory, boolean saveTracker) {
        JSONObject out = new JSONObject();
        try {
            String cat = detectAgendaCategory(rawCategory);
            String label = agendaCategoryLabel(cat);
            JSONArray headlines = fetchTurkeyAgendaRss(cat, 10);
            JSONArray links = new JSONArray();

            if (headlines.length() == 0) {
                out.put("ok", false);
                out.put("summary", "🗞️ Şu an canlı gündem başlıkları alınamadı, biraz sonra tekrar dene.");
                out.put("links", links);
                return out;
            }

            String topTitle = headlines.getJSONObject(0).optString("title", "");
            if (saveTracker) {
                JSONObject tracker = new JSONObject();
                tracker.put("type", "agenda");
                tracker.put("name", label);
                tracker.put("query", cat);
                tracker.put("externalId", "agenda_" + cat);
                tracker.put("lastSeenId", topTitle);
                tracker.put("lastTitle", topTitle);
                tracker.put("lastCheckedMs", System.currentTimeMillis());
                M11TrackerStore.upsertTracker(ctx, tracker);
            }

            StringBuilder rawLines = new StringBuilder();
            for (int i = 0; i < headlines.length(); i++) {
                JSONObject h = headlines.getJSONObject(i);
                String t = h.optString("title");
                String u = h.optString("url");
                rawLines.append("- ").append(t).append("\n");
                if (i < 5 && !u.isEmpty()) {
                    links.put(new JSONObject().put("label", "🗞️ " + t).put("url", u));
                }
            }

            // Use LLM to synthesize a clean, crisp Turkish gündem summary from the REAL live headlines!
            String synthSys = "Sen M11 haber ve gündem asistanısın. Aşağıdaki CANLI " + label.toUpperCase(Locale.ROOT)
                    + " başlıklarını okuyup kullanıcıya bugün gündemde öne çıkan 5-6 gelişmeyi madde madde, net, objektif, kısa ve anlaşılır Türkçe ile özetle (sadece verilen haberlere dayan, uydurma yapma).\n"
                    + "SADECE JSON döndür: {\"reply\":\"🗞️ ...\"}\n\nCANLI BAŞLIKLAR:\n" + rawLines;

            String geminiKey = M11TrackerStore.getGeminiApiKey(ctx);
            String rawLlm = !geminiKey.isEmpty()
                    ? callGeminiJson(geminiKey, synthSys, null, originalMsg)
                    : callPollinationsJson(synthSys, null, originalMsg);

            JSONObject parsed = parseLlmJson(rawLlm);
            String summary;
            if (parsed != null && !parsed.optString("reply", "").trim().isEmpty()) {
                summary = parsed.optString("reply").trim();
            } else {
                StringBuilder fb = new StringBuilder("🗞️ Canlı " + label + " Özeti:\n\n");
                for (int i = 0; i < Math.min(6, headlines.length()); i++) {
                    fb.append("• ").append(headlines.getJSONObject(i).optString("title")).append("\n");
                }
                summary = fb.toString().trim();
            }

            if (saveTracker) {
                summary = "📡 " + label + " canlı takibe alındı! Yeni son dakika gelişmeleri telefonuna ve saatine bildirim olarak gelecek.\n\n" + summary;
            }

            out.put("ok", true);
            out.put("summary", summary);
            out.put("links", links);
        } catch (Exception e) {
            try {
                out.put("ok", false);
                out.put("summary", "⚠️ Gündem alınamadı: " + e.getMessage());
                out.put("links", new JSONArray());
            } catch (Exception ignored) {}
        }
        return out;
    }

    public static JSONArray fetchGoogleNewsTr(String query, int limit) {
        try {
            String url = "https://news.google.com/rss/search?q="
                    + URLEncoder.encode(query, "UTF-8") + "&hl=tr&gl=TR&ceid=TR:tr";
            return parseGoogleNewsRssUrl(url, limit);
        } catch (Exception ignored) {
            return new JSONArray();
        }
    }

    private static JSONArray parseGoogleNewsRssUrl(String url, int limit) {
        JSONArray out = new JSONArray();
        try {
            String xml = httpGet(url, 10000);
            Matcher m = Pattern.compile("<item>\\s*<title>(.*?)</title>\\s*<link>(.*?)</link>.*?<pubDate>(.*?)</pubDate>.*?</item>", Pattern.DOTALL).matcher(xml);
            while (m.find() && out.length() < limit) {
                String title = unescapeXml(stripCdata(m.group(1)).trim());
                String link = unescapeXml(stripCdata(m.group(2)).trim());
                String pub = unescapeXml(stripCdata(m.group(3)).trim());
                if (title.isEmpty()) continue;
                JSONObject item = new JSONObject();
                item.put("title", title);
                item.put("url", link);
                item.put("pubDate", pub);
                out.put(item);
            }
        } catch (Exception ignored) {}
        return out;
    }

    // ==================== BACKGROUND CONTINUOUS TRACKER SYNC ====================
    public static String syncAllTrackersInBackground(Context ctx, boolean postAlerts) {
        JSONObject summary = new JSONObject();
        int newAlerts = 0;
        int newMatchesAdded = 0;
        try {
            if (!OtaUpdateManager.isOnline(ctx)) {
                summary.put("ok", false);
                summary.put("message", "Çevrimdışı");
                return summary.toString();
            }
            JSONArray trackers = M11TrackerStore.getTrackers(ctx);
            JSONArray newPendingPlans = new JSONArray();
            boolean modified = false;

            for (int i = 0; i < trackers.length(); i++) {
                JSONObject t = trackers.optJSONObject(i);
                if (t == null) continue;
                String type = t.optString("type", "");
                t.put("lastCheckedMs", System.currentTimeMillis());

                if ("youtube".equals(type)) {
                    String cid = t.optString("externalId", "");
                    if (cid.isEmpty()) continue;
                    JSONArray vids = fetchYouTubeAtomVideos(cid);
                    if (vids.length() > 0) {
                        JSONObject latest = vids.getJSONObject(0);
                        String vid = latest.optString("videoId", "");
                        String prev = t.optString("lastSeenId", "");
                        if (!vid.isEmpty() && !vid.equals(prev)) {
                            t.put("lastSeenId", vid);
                            t.put("lastTitle", latest.optString("title", ""));
                            modified = true;
                            if (!prev.isEmpty() && postAlerts) {
                                newAlerts++;
                                PlanAlarmReceiver.postOsNotification(
                                        ctx,
                                        "📺 " + t.optString("name", "YouTube"),
                                        "Yeni video: " + latest.optString("title", ""),
                                        0,
                                        "sound_vibrate",
                                        "chime",
                                        "m11_yt_" + vid,
                                        false,
                                        true
                                );
                            }
                        }
                    }
                } else if ("team".equals(type)) {
                    String tid = t.optString("externalId", "");
                    String sport = t.optString("sport", "soccer");
                    String league = t.optString("league", "tur.1");
                    int minsBefore = t.optInt("minutesBefore", 15);
                    if (tid.isEmpty()) continue;

                    Set<String> known = new HashSet<>();
                    JSONArray ak = t.optJSONArray("addedKeys");
                    if (ak != null) {
                        for (int k = 0; k < ak.length(); k++) known.add(ak.optString(k));
                    } else {
                        ak = new JSONArray();
                    }

                    JSONArray fixtures = fetchUpcomingFixtures(sport, league, tid);
                    long now = System.currentTimeMillis();
                    for (int f = 0; f < Math.min(6, fixtures.length()); f++) {
                        JSONObject fx = fixtures.optJSONObject(f);
                        if (fx == null) continue;
                        long kickoffMs = fx.optLong("kickoffMs", 0L);
                        if (kickoffMs <= now) continue;
                        String fxId = fx.optString("id", String.valueOf(kickoffMs));
                        String srcKey = "m11_match_" + tid + "_" + fxId;
                        if (known.contains(srcKey)) continue;

                        long remMs = kickoffMs - (minsBefore * 60_000L);
                        if (remMs <= now + 60_000L) remMs = kickoffMs;
                        Calendar calRem = Calendar.getInstance();
                        calRem.setTimeInMillis(remMs);
                        Calendar calKick = Calendar.getInstance();
                        calKick.setTimeInMillis(kickoffMs);

                        String dateIso = fmtDate(calRem);
                        String remHm = fmtHm(calRem);
                        String kickHm = fmtHm(calKick);
                        String matchTitle = fx.optString("title", t.optString("name") + " Maçı");

                        JSONObject plan = new JSONObject();
                        plan.put("sourceKey", srcKey);
                        plan.put("title", "⚽ " + matchTitle);
                        plan.put("note", "Maç saati: " + kickHm + " · M11 Otomatik Takip");
                        plan.put("date", dateIso);
                        plan.put("times", new JSONArray().put(remHm));
                        plan.put("repeat", "once");
                        plan.put("cat", "urgent");
                        plan.put("sendToWatch", true);
                        newPendingPlans.put(plan);

                        ak.put(srcKey);
                        known.add(srcKey);
                        t.put("lastTitle", "⚽ " + matchTitle);
                        newMatchesAdded++;
                        modified = true;

                        // Also schedule the exact native Android alarm immediately in background!
                        scheduleBackgroundMatchAlarm(ctx, srcKey, "⚽ " + matchTitle, "Maç saati: " + kickHm, calRem, remHm);
                    }
                    t.put("addedKeys", ak);
                } else if ("agenda".equals(type)) {
                    String cat = t.optString("query", "genel");
                    JSONArray news = fetchTurkeyAgendaRss(cat, 3);
                    if (news.length() > 0) {
                        String topTitle = news.getJSONObject(0).optString("title", "");
                        String prev = t.optString("lastSeenId", "");
                        if (!topTitle.isEmpty() && !topTitle.equals(prev)) {
                            t.put("lastSeenId", topTitle);
                            t.put("lastTitle", topTitle);
                            modified = true;
                            if (!prev.isEmpty() && postAlerts) {
                                newAlerts++;
                                PlanAlarmReceiver.postOsNotification(
                                        ctx,
                                        "🗞️ " + t.optString("name", "Son Dakika Gündem"),
                                        topTitle,
                                        0,
                                        "sound_vibrate",
                                        "chime",
                                        "m11_ag_" + Math.abs(topTitle.hashCode()),
                                        false,
                                        true
                                );
                            }
                        }
                    }
                } else if ("topic".equals(type)) {
                    String q = t.optString("query", t.optString("name", ""));
                    if (q.isEmpty()) continue;
                    JSONArray news = fetchGoogleNewsTr(q, 3);
                    if (news.length() > 0) {
                        String topTitle = news.getJSONObject(0).optString("title", "");
                        String prev = t.optString("lastSeenId", "");
                        if (!topTitle.isEmpty() && !topTitle.equals(prev)) {
                            t.put("lastSeenId", topTitle);
                            t.put("lastTitle", topTitle);
                            modified = true;
                            if (!prev.isEmpty() && postAlerts) {
                                newAlerts++;
                                PlanAlarmReceiver.postOsNotification(
                                        ctx,
                                        "📰 M11 Takip · " + t.optString("name"),
                                        topTitle,
                                        0,
                                        "sound_vibrate",
                                        "chime",
                                        "m11_topic_" + Math.abs(topTitle.hashCode()),
                                        false,
                                        true
                                );
                            }
                        }
                    }
                }
            }

            if (modified) M11TrackerStore.saveTrackers(ctx, trackers);
            if (newPendingPlans.length() > 0) M11TrackerStore.queuePendingPlans(ctx, newPendingPlans);

            summary.put("ok", true);
            summary.put("trackerCount", trackers.length());
            summary.put("newAlerts", newAlerts);
            summary.put("newMatchesAdded", newMatchesAdded);
            summary.put("trackers", trackers);
        } catch (Exception e) {
            try {
                summary.put("ok", false);
                summary.put("error", e.getMessage());
            } catch (Exception ignored) {}
        }
        return summary.toString();
    }

    private static void scheduleBackgroundMatchAlarm(Context ctx, String planId, String title, String note, Calendar cal, String hm) {
        try {
            android.app.AlarmManager am = (android.app.AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            long trigMs = cal.getTimeInMillis();
            if (trigMs <= System.currentTimeMillis()) return;
            long epoch = System.currentTimeMillis();
            String slotKey = planId + "_s0";

            android.content.Intent intent = new android.content.Intent(ctx, PlanAlarmReceiver.class);
            intent.putExtra(PlanAlarmReceiver.EXTRA_PLAN_ID, planId);
            intent.putExtra(PlanAlarmReceiver.EXTRA_SLOT_KEY, slotKey);
            intent.putExtra(PlanAlarmReceiver.EXTRA_TITLE, title);
            intent.putExtra(PlanAlarmReceiver.EXTRA_NOTE, note);
            intent.putExtra(PlanAlarmReceiver.EXTRA_TIME, hm);
            intent.putExtra(PlanAlarmReceiver.EXTRA_ALERT_STYLE, "sound_vibrate");
            intent.putExtra(PlanAlarmReceiver.EXTRA_SOUND_TONE, "chime");
            intent.putExtra(PlanAlarmReceiver.EXTRA_REPEAT_DAYS, 0);
            intent.putExtra(PlanAlarmReceiver.EXTRA_SEND_WATCH, true);
            intent.putExtra(PlanAlarmReceiver.EXTRA_EPOCH, epoch);

            int flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT;
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                flags |= android.app.PendingIntent.FLAG_IMMUTABLE;
            }
            android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(ctx, Math.abs(slotKey.hashCode()), intent, flags);
            PlanAlarmReceiver.scheduleExactClock(ctx, am, trigMs, pi);
            PlanAlarmReceiver.saveSlotToRegistry(ctx, planId, slotKey, title, note, hm, "sound_vibrate", "chime", 0, true, trigMs, epoch);
        } catch (Exception ignored) {}
    }

    // ==================== DETERMINISTIC TURKISH NLU SAFETY NET ====================
    private static JSONObject enforceObviousLiveToolIfMissed(String msg, JSONObject decision) {
        if (decision == null) return null;
        String tool = decision.optString("tool", "NONE").toUpperCase(Locale.ROOT);
        if (!"NONE".equals(tool)) return decision;

        String low = foldTr(msg);
        boolean hasPlans = decision.optJSONArray("plansToAdd") != null && decision.optJSONArray("plansToAdd").length() > 0;
        if (hasPlans) return decision;

        try {
            if (low.contains("gundem") || low.contains("son dakika") || low.contains("bugun ne oldu") || low.contains("haberlerde ne var")) {
                boolean wantsTrack = low.contains("takip") || low.contains("bildir") || low.contains("haber ver");
                decision.put("tool", wantsTrack ? "TRACK_AGENDA" : "GET_AGENDA");
                decision.put("toolQuery", detectAgendaCategory(msg));
                return decision;
            }
            if (low.contains("youtube") || low.contains("kanal")) {
                String ch = cleanYouTubeQuery(msg);
                if (!ch.isEmpty()) {
                    decision.put("tool", "TRACK_YOUTUBE");
                    decision.put("toolQuery", ch);
                    return decision;
                }
            }
            if (low.contains("mac") || low.contains("fikstur")) {
                String tm = extractTeamFromTurkish(msg);
                if (!tm.isEmpty()) {
                    decision.put("tool", "TRACK_TEAM");
                    decision.put("toolQuery", tm);
                    decision.put("minutesBefore", 15);
                    return decision;
                }
            }
        } catch (Exception ignored) {}
        return decision;
    }

    private static JSONObject runDeterministicTurkishNlu(Context ctx, String msg) {
        JSONObject d = new JSONObject();
        try {
            String low = foldTr(msg);
            d.put("tool", "NONE");
            d.put("toolQuery", "");
            d.put("minutesBefore", 15);
            d.put("plansToAdd", new JSONArray());

            if (low.contains("takiplerim") || low.contains("neleri takip")) {
                d.put("tool", "LIST_TRACKERS");
                return d;
            }
            if ((low.contains("sil") || low.contains("kaldir") || low.contains("iptal")) && low.contains("takip")) {
                String target = msg.replaceAll("(?i)(takibini|takibi|takipten|sil|kaldır|kaldir|iptal|et|çıkar|cikar)", "").trim();
                d.put("tool", "REMOVE_TRACKER");
                d.put("toolQuery", target);
                return d;
            }
            if (low.contains("gundem") || low.contains("son dakika") || low.contains("bugun ne oldu") || low.contains("haberlerde ne var")) {
                boolean wantsTrack = low.contains("takip") || low.contains("bildir") || low.contains("haber ver");
                d.put("tool", wantsTrack ? "TRACK_AGENDA" : "GET_AGENDA");
                d.put("toolQuery", detectAgendaCategory(msg));
                return d;
            }
            if (low.contains("youtube") || low.contains("kanal")) {
                d.put("tool", "TRACK_YOUTUBE");
                d.put("toolQuery", cleanYouTubeQuery(msg));
                return d;
            }
            if (low.contains("mac") || low.contains("fikstur")) {
                String tm = extractTeamFromTurkish(msg);
                if (!tm.isEmpty()) {
                    d.put("tool", "TRACK_TEAM");
                    d.put("toolQuery", tm);
                    return d;
                }
            }
            if (low.contains("takip et") || low.contains("gelismeleri") || low.contains("haber ver")) {
                String topic = msg.replaceAll("(?i)(gelişmelerini|gelismelerini|gelişmeleri|gelismeleri|takip et|haber ver|hatırlat|hatirlat|hatırlar|bana|lütfen)", "").trim();
                if (!topic.isEmpty()) {
                    d.put("tool", "TRACK_TOPIC");
                    d.put("toolQuery", topic);
                    return d;
                }
            }

            // Parse direct Turkish reminder (works 100% OFFLINE!)
            JSONObject parsedPlan = parseTurkishDirectReminder(msg);
            if (parsedPlan != null) {
                d.put("plansToAdd", new JSONArray().put(parsedPlan));
                String tm = parsedPlan.optJSONArray("times") != null && parsedPlan.optJSONArray("times").length() > 0
                        ? parsedPlan.optJSONArray("times").optString(0) : "";
                d.put("reply", "✅ \"" + parsedPlan.optString("title") + "\" için " + parsedPlan.optString("date") + " " + tm + " hatırlatmasını ekledim!");
                return d;
            }

            // Otherwise search live web
            if (OtaUpdateManager.isOnline(ctx) && (low.contains("ne zaman") || low.contains("kac") || low.contains("kim") || low.contains("haber") || low.contains("bul"))) {
                d.put("tool", "WEB_SEARCH");
                d.put("toolQuery", msg);
                return d;
            }

            d.put("reply", "M11 hazır! Mesela şunları söyleyebilirsin:\n• \"Beşiktaş'ın maçlarını hatırlat\"\n• \"Daha 17 YouTube kanalındaki gelişmeleri hatırlat\"\n• \"Yarın saat 09:00 ilaç içmeyi hatırlat\"\n• \"30 dakika sonra fırını kapat\"");
        } catch (Exception ignored) {}
        return d;
    }

    private static JSONObject parseTurkishDirectReminder(String msg) {
        try {
            String low = foldTr(msg);
            Calendar cal = Calendar.getInstance();
            String repeat = "once";
            List<String> times = new ArrayList<>();
            boolean hasTimeSignal = false;

            // Relative: "15 dakika sonra", "2 saat sonra"
            Matcher mRelMin = Pattern.compile("(\\d{1,3})\\s*(dk|dakika)\\s*sonra").matcher(low);
            Matcher mRelHr = Pattern.compile("(\\d{1,2})\\s*(sa|saat)\\s*sonra").matcher(low);
            if (mRelMin.find()) {
                cal.add(Calendar.MINUTE, Integer.parseInt(mRelMin.group(1)));
                times.add(fmtHm(cal));
                hasTimeSignal = true;
            } else if (mRelHr.find()) {
                cal.add(Calendar.HOUR_OF_DAY, Integer.parseInt(mRelHr.group(1)));
                times.add(fmtHm(cal));
                hasTimeSignal = true;
            }

            if (low.contains("her gun")) repeat = "daily";
            else if (low.contains("hafta ici")) repeat = "weekdays";
            else if (low.contains("yarin")) cal.add(Calendar.DAY_OF_YEAR, 1);
            else if (low.contains("obur gun")) cal.add(Calendar.DAY_OF_YEAR, 2);

            // Explicit HH:MM or HH.MM
            if (times.isEmpty()) {
                Matcher mHm = Pattern.compile("\\b([01]?\\d|2[0-3])[:.]([0-5]\\d)\\b").matcher(low);
                while (mHm.find()) {
                    int h = Integer.parseInt(mHm.group(1));
                    int m = Integer.parseInt(mHm.group(2));
                    times.add(String.format(Locale.ROOT, "%02d:%02d", h, m));
                    hasTimeSignal = true;
                }
            }
            // "saat 9da", "akşam 8", "sabah 7 buçuk"
            if (times.isEmpty()) {
                Matcher mSaat = Pattern.compile("(saat|sabah|oglen|aksam|gece)\\s*(\\d{1,2})(\\s*bucuk)?").matcher(low);
                if (mSaat.find()) {
                    String part = mSaat.group(1);
                    int h = Integer.parseInt(mSaat.group(2));
                    int m = mSaat.group(3) != null ? 30 : 0;
                    if (("aksam".equals(part) || "gece".equals(part)) && h >= 1 && h <= 11) h += 12;
                    if (h >= 0 && h <= 23) {
                        times.add(String.format(Locale.ROOT, "%02d:%02d", h, m));
                        hasTimeSignal = true;
                    }
                }
            }

            boolean wantsReminder = hasTimeSignal || low.contains("hatirlat") || low.contains("ekle") || low.contains("unutma") || low.contains("alarm");
            if (!wantsReminder) return null;

            if (times.isEmpty()) {
                cal.add(Calendar.MINUTE, 15);
                times.add(fmtHm(cal));
            }

            String title = msg.replaceAll("(?i)(bana|lütfen|lutfen|hatırlat|hatirlat|hatırlar|alarm kur|plan ekle|ekle|unutma|yarın|yarin|bugün|bugun|öbür gün|her gün|her gun|hafta içi|hafta ici|\\d{1,3}\\s*(dk|dakika|sa|saat)\\s*sonra|(saat|sabah|öğlen|oglen|akşam|aksam|gece)\\s*\\d{1,2}(\\s*buçuk|bucuk)?['’]?(da|de|ta|te)?|\\b\\d{1,2}[:.]\\d{2}['’]?(da|de|ta|te)?)", "")
                    .replaceAll("\\s+", " ")
                    .trim();
            if (title.length() < 2) title = msg.trim();
            title = Character.toUpperCase(title.charAt(0)) + title.substring(1);

            JSONObject p = new JSONObject();
            p.put("title", title);
            p.put("note", "M11 ile eklendi");
            p.put("date", fmtDate(cal));
            JSONArray tArr = new JSONArray();
            for (String t : times) tArr.put(t);
            p.put("times", tArr);
            p.put("repeat", repeat);
            p.put("cat", low.contains("ilac") || low.contains("acil") ? "urgent" : (low.contains("ders") || low.contains("toplanti") ? "work" : "personal"));
            p.put("sendToWatch", true);
            return p;
        } catch (Exception ignored) {
            return null;
        }
    }

    // ==================== HELPERS ====================
    private static JSONArray sanitizePlansArray(JSONArray raw) {
        JSONArray out = new JSONArray();
        if (raw == null) return out;
        String today = fmtDate(Calendar.getInstance());
        for (int i = 0; i < raw.length(); i++) {
            JSONObject p = raw.optJSONObject(i);
            if (p == null) continue;
            String title = p.optString("title", "").trim();
            if (title.isEmpty()) continue;
            try {
                JSONObject clean = new JSONObject();
                clean.put("title", title);
                clean.put("note", p.optString("note", "").trim());
                String d = p.optString("date", today).trim();
                clean.put("date", d.length() == 10 ? d : today);
                JSONArray ts = p.optJSONArray("times");
                JSONArray validTs = new JSONArray();
                if (ts != null) {
                    for (int k = 0; k < ts.length(); k++) {
                        String hm = ts.optString(k, "").trim();
                        if (hm.matches("^([01]?\\d|2[0-3]):[0-5]\\d$")) {
                            String[] sp = hm.split(":");
                            validTs.put(String.format(Locale.ROOT, "%02d:%02d", Integer.parseInt(sp[0]), Integer.parseInt(sp[1])));
                        }
                    }
                }
                clean.put("times", validTs);
                clean.put("repeat", p.optString("repeat", "once"));
                if (p.optJSONArray("weekdays") != null) clean.put("weekdays", p.optJSONArray("weekdays"));
                clean.put("cat", p.optString("cat", "personal"));
                if (p.has("sourceKey")) clean.put("sourceKey", p.optString("sourceKey"));
                clean.put("sendToWatch", p.optBoolean("sendToWatch", true));
                out.put(clean);
            } catch (Exception ignored) {}
        }
        return out;
    }

    private static String normalizeTeamSearchQuery(String raw) {
        String folded = foldTr(raw).replaceAll("['’](in|un|nin|nun)\\b", "").trim();
        for (Map.Entry<String, String> e : TURKISH_TEAM_ALIASES.entrySet()) {
            if (folded.contains(e.getKey())) return e.getValue();
        }
        String cleaned = foldTr(raw)
                .replaceAll("\\b(maclarini|maclari|maci|mac|fiksturu|fikstur|hatirlat|hatirlar|takip|et|ekle|bana|sadece|takiminin)\\b", "")
                .replaceAll("['’](in|un|nin|nun)\\b", "")
                .replaceAll("\\s+", " ")
                .trim();
        return cleaned.isEmpty() ? foldTr(raw) : cleaned;
    }

    private static String extractTeamFromTurkish(String msg) {
        String folded = foldTr(msg);
        for (Map.Entry<String, String> e : TURKISH_TEAM_ALIASES.entrySet()) {
            if (folded.contains(e.getKey())) return e.getValue();
        }
        String cleaned = msg.replaceAll("(?i)(maçlarını|maclarini|maçları|maclari|maçı|maci|maç|mac|fikstürünü|fiksturu|fikstür|hatırlat|hatirlat|hatırlar|takip et|ekle|bana|sadece|takımının|takiminin)", "")
                .replaceAll("['’](ın|in|un|ün|nın|nin|nun|nün)", "")
                .replaceAll("\\s+", " ")
                .trim();
        return cleaned;
    }

    private static String cleanYouTubeQuery(String raw) {
        if (raw == null) return "";
        String s = raw.replaceAll("(?i)(youtube\\s*kanalındaki|youtube\\s*kanalı|youtube\\s*kanali|youtube\\s*kanalını|youtube\\s*kanalini|youtube|kanalındaki|kanalı|kanali|kanalını|kanalini|kanal|videolarını|videolarini|yeni\\s*video|gelişmelerini|gelismelerini|gelişmeleri|gelismeleri|hatırlat|hatirlat|hatırlar|takip\\s*et|haber\\s*ver|bildir|ekle|bana|veya|lütfen|lutfen)", "")
                .replaceAll("\\s+", " ")
                .trim();
        return s.isEmpty() ? raw.trim() : s;
    }

    private static String foldTr(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT)
                .replace('ç', 'c').replace('ğ', 'g').replace('ı', 'i')
                .replace('İ', 'i').replace('ö', 'o').replace('ş', 's').replace('ü', 'u');
    }

    private static long parseIsoUtcMillis(String iso) {
        if (iso == null || iso.isEmpty()) return 0L;
        String[] fmts = {
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm'Z'",
                "yyyy-MM-dd'T'HH:mm:ssXXX"
        };
        for (String f : fmts) {
            try {
                SimpleDateFormat sdf = new SimpleDateFormat(f, Locale.ROOT);
                sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date d = sdf.parse(iso);
                if (d != null) return d.getTime();
            } catch (Exception ignored) {}
        }
        return 0L;
    }

    private static String fmtDate(Calendar c) {
        return String.format(Locale.ROOT, "%04d-%02d-%02d",
                c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    private static String fmtHm(Calendar c) {
        return String.format(Locale.ROOT, "%02d:%02d",
                c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }

    private static String fmtPrettyDate(Calendar c) {
        String[] months = {"Oca", "Şub", "Mar", "Nis", "May", "Haz", "Tem", "Ağu", "Eyl", "Eki", "Kas", "Ara"};
        return c.get(Calendar.DAY_OF_MONTH) + " " + months[c.get(Calendar.MONTH)];
    }

    private static String stripCdata(String s) {
        if (s == null) return "";
        return s.replace("<![CDATA[", "").replace("]]>", "");
    }

    private static String unescapeXml(String s) {
        if (s == null) return "";
        return s.replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'");
    }

    private static String unescapeJsonString(String s) {
        if (s == null) return "";
        try {
            return new JSONObject("{\"v\":\"" + s + "\"}").getString("v");
        } catch (Exception ignored) {
            return s;
        }
    }

    private static String httpGet(String urlStr, int readTimeoutMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        try {
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(8000);
            c.setReadTimeout(readTimeoutMs);
            c.setRequestProperty("User-Agent", DESKTOP_UA);
            c.setRequestProperty("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.8");
            int code = c.getResponseCode();
            if (code != 200) throw new RuntimeException("HTTP " + code);
            return readStream(c.getInputStream());
        } finally {
            c.disconnect();
        }
    }

    private static String readStream(InputStream is) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            char[] buf = new char[8192];
            int n;
            while ((n = br.read(buf)) > 0) sb.append(buf, 0, n);
        }
        return sb.toString();
    }
}
