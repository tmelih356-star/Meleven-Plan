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
 * M11 Pro Agentic AI Assistant Engine (v26.0 — Pure Java, Zero External Dependencies):
 * - Direct Latest Google Gemini 2.5 Pro (+ Google Search Grounding!) with automatic fallback to
 *   Gemini 2.5 Flash -> Free Live LLM (Pollinations openai-fast) -> Native Turkish NLU Engine.
 * - Multi-Action Execution: can perform MULTIPLE actions in a single prompt:
 *   ADD_PLAN, COMPLETE_PLAN, DELETE_PLAN, RESCHEDULE_PLAN, TRACK_TEAM, TRACK_YOUTUBE,
 *   TRACK_AGENDA, GET_AGENDA, TRACK_TOPIC, WEB_SEARCH, REMOVE_MISSION, CHANGE_THEME,
 *   SYNC_EMAILS, SEND_WATCH_TEST.
 * - Real Live Web Data Collectors (Zero CORS):
 *   * DuckDuckGo Live Full-Web Search (html.duckduckgo.com)
 *   * Google News Turkey Top Headlines + Category Feeds (Genel, Ekonomi, Spor, Teknoloji, Dünya, Bilim)
 *   * ESPN Global Live Team Search & Exact Fixture Schedules (Süper Lig, UEFA, NBA, Europe)
 *   * YouTube Live Channel Resolver & Unlimited Official Atom Feeds (videos.xml)
 */
public class M11AssistantEngine {

    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36";
    private static final String POLLINATIONS_URL = "https://text.pollinations.ai/openai";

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

    // ==================== MAIN CONVERSATIONAL & MULTI-ACTION ENTRY POINT ====================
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
            boolean usedNativeGoogleSearch = false;

            // 1) Try Direct Gemini 2.5 Pro -> Gemini 2.5 Flash -> Free Pollinations openai-fast
            if (online) {
                String systemPrompt = buildSystemPrompt(ctx, appCtx);
                JSONArray history = appCtx.optJSONArray("history");
                String geminiKey = M11TrackerStore.getGeminiApiKey(ctx);
                String prefModel = M11TrackerStore.getGeminiModel(ctx);
                String rawLlm = null;

                if (!geminiKey.isEmpty()) {
                    // Try user-chosen Gemini model WITH Google Search Grounding first!
                    rawLlm = callGemini(geminiKey, prefModel, systemPrompt, history, msg, true);
                    if (rawLlm != null) {
                        usedNativeGoogleSearch = true;
                        aiSource = M11TrackerStore.MODEL_GEMINI_PRO.equals(prefModel)
                                ? "M11 · Gemini 2.5 Pro 🌐"
                                : "M11 · Gemini 2.5 Flash 🌐";
                    }
                    // Fallback to Gemini 2.5 Flash if Pro hit free-tier RPM/quota
                    if (rawLlm == null && M11TrackerStore.MODEL_GEMINI_PRO.equals(prefModel)) {
                        rawLlm = callGemini(geminiKey, M11TrackerStore.MODEL_GEMINI_FLASH, systemPrompt, history, msg, true);
                        if (rawLlm != null) {
                            usedNativeGoogleSearch = true;
                            aiSource = "M11 · Gemini 2.5 Flash 🌐";
                        }
                    }
                    // Fallback without Google Search tool if needed
                    if (rawLlm == null) {
                        rawLlm = callGemini(geminiKey, M11TrackerStore.MODEL_GEMINI_FLASH, systemPrompt, history, msg, false);
                        if (rawLlm != null) aiSource = "M11 · Gemini 2.5";
                    }
                }

                if (rawLlm == null) {
                    rawLlm = callPollinations(systemPrompt, history, msg);
                    if (rawLlm != null) aiSource = "M11 AI · Canlı Web";
                }
                if (rawLlm != null) {
                    decision = parseLlmJson(rawLlm);
                }
            }

            // 2) Unbreakable Native Turkish NLU Fallback
            if (decision == null) {
                decision = runDeterministicTurkishNlu(ctx, msg);
                aiSource = online ? "M11 Akıllı Motor" : "M11 Çevrimdışı";
            }

            // 3) Normalize legacy single tool/plansToAdd + multi-action array into unified actions list
            JSONArray actions = normalizeActions(decision);
            actions = enforceMissedIntentActions(msg, actions, usedNativeGoogleSearch, online);

            // 4) Execute EVERY requested action (multi-action supported!)
            JSONArray plansToAdd = new JSONArray();
            JSONArray appActions = new JSONArray(); // COMPLETE_PLAN, DELETE_PLAN, RESCHEDULE_PLAN, CHANGE_THEME, SYNC_EMAILS, SEND_WATCH_TEST
            JSONArray links = new JSONArray();
            List<String> toolSummaries = new ArrayList<>();
            boolean replaceReplyWithTool = false;

            for (int i = 0; i < actions.length(); i++) {
                JSONObject act = actions.optJSONObject(i);
                if (act == null) continue;
                String type = act.optString("type", "").toUpperCase(Locale.ROOT).trim();
                String query = act.optString("query", act.optString("target", "")).trim();
                int minsBefore = act.optInt("minutesBefore", 15);
                if (minsBefore < 0 || minsBefore > 180) minsBefore = 15;

                if ("ADD_PLAN".equals(type)) {
                    JSONArray one = sanitizePlansArray(new JSONArray().put(act));
                    for (int k = 0; k < one.length(); k++) plansToAdd.put(one.optJSONObject(k));
                } else if ("COMPLETE_PLAN".equals(type) || "DELETE_PLAN".equals(type)
                        || "RESCHEDULE_PLAN".equals(type) || "CHANGE_THEME".equals(type)
                        || "SYNC_EMAILS".equals(type) || "SEND_WATCH_TEST".equals(type)) {
                    appActions.put(act);
                } else if ("TRACK_TEAM".equals(type) && !query.isEmpty()) {
                    if (!online) {
                        toolSummaries.add("📵 Maç fikstürü için internet bağlantısı gerekir.");
                    } else {
                        JSONObject teamRes = executeTrackTeam(ctx, query, minsBefore);
                        if (teamRes.optBoolean("ok")) {
                            JSONArray mp = teamRes.optJSONArray("plans");
                            if (mp != null) {
                                for (int k = 0; k < mp.length(); k++) plansToAdd.put(mp.optJSONObject(k));
                            }
                            toolSummaries.add(teamRes.optString("summary", ""));
                            replaceReplyWithTool = true;
                        } else {
                            JSONObject fb = executeTrackTopic(ctx, query + " maçı", true);
                            toolSummaries.add(teamRes.optString("error", "") + "\n" + fb.optString("summary", ""));
                            appendLinks(links, fb.optJSONArray("links"));
                            replaceReplyWithTool = true;
                        }
                    }
                } else if ("TRACK_YOUTUBE".equals(type) && !query.isEmpty()) {
                    if (!online) {
                        toolSummaries.add("📵 YouTube kanal takibi başlatmak için internet gerekir.");
                    } else {
                        JSONObject ytRes = executeTrackYouTube(ctx, query);
                        toolSummaries.add(ytRes.optString("summary", ""));
                        appendLinks(links, ytRes.optJSONArray("links"));
                        replaceReplyWithTool = true;
                    }
                } else if ("GET_AGENDA".equals(type) || "TRACK_AGENDA".equals(type)) {
                    if (!online) {
                        toolSummaries.add("📵 Canlı Türkiye gündemi için internet bağlantısı gerekir.");
                    } else {
                        boolean saveTrk = "TRACK_AGENDA".equals(type);
                        JSONObject agRes = executeAgendaBriefing(ctx, msg, query.isEmpty() ? msg : query, saveTrk);
                        toolSummaries.add(agRes.optString("summary", ""));
                        appendLinks(links, agRes.optJSONArray("links"));
                        replaceReplyWithTool = true;
                    }
                } else if ("TRACK_TOPIC".equals(type) && !query.isEmpty()) {
                    if (!online) {
                        toolSummaries.add("📵 Canlı konu takibi için internet bağlantısı gerekir.");
                    } else {
                        JSONObject tpRes = executeTrackTopic(ctx, query, true);
                        toolSummaries.add(tpRes.optString("summary", ""));
                        appendLinks(links, tpRes.optJSONArray("links"));
                        replaceReplyWithTool = true;
                    }
                } else if ("WEB_SEARCH".equals(type) && !query.isEmpty()) {
                    if (!online) {
                        toolSummaries.add("📵 Web araması için internet bağlantısı gerekir.");
                    } else {
                        JSONObject sr = executeFullWebSearchWithSynthesis(ctx, msg, query);
                        toolSummaries.add(sr.optString("summary", ""));
                        appendLinks(links, sr.optJSONArray("links"));
                        JSONArray ep = sanitizePlansArray(sr.optJSONArray("plansToAdd"));
                        for (int k = 0; k < ep.length(); k++) plansToAdd.put(ep.optJSONObject(k));
                        replaceReplyWithTool = true;
                    }
                } else if ("REMOVE_MISSION".equals(type) && !query.isEmpty()) {
                    boolean rm = M11TrackerStore.removeTracker(ctx, query);
                    toolSummaries.add(rm ? ("🗑️ \"" + query + "\" görevi kaldırıldı.") : ("⚠️ \"" + query + "\" adında aktif görev bulunamadı."));
                    replaceReplyWithTool = true;
                } else if ("LIST_MISSIONS".equals(type)) {
                    JSONArray trks = M11TrackerStore.getTrackers(ctx);
                    if (trks.length() == 0) {
                        toolSummaries.add("🎯 Şu an aktif M11 görevin yok. Üstten Görevler sekmesinden veya sohbetten YouTube kanalı, takım maçı, gündem veya özel konu takibi ekleyebilirsin!");
                    } else {
                        StringBuilder sb = new StringBuilder("🎯 Aktif M11 Görevlerin (").append(trks.length()).append("):\n");
                        for (int k = 0; k < trks.length(); k++) {
                            JSONObject t = trks.optJSONObject(k);
                            if (t == null) continue;
                            String st = t.optBoolean("enabled", true) ? "🟢" : "⏸";
                            sb.append("• ").append(st).append(" ").append(iconForType(t.optString("type"))).append(" ").append(t.optString("name")).append("\n");
                        }
                        toolSummaries.add(sb.toString().trim());
                    }
                    replaceReplyWithTool = true;
                }
            }

            String baseReply = decision.optString("reply", "").trim();
            String finalReply;
            if (!toolSummaries.isEmpty()) {
                StringBuilder joined = new StringBuilder();
                if (!replaceReplyWithTool && !baseReply.isEmpty()) {
                    joined.append(baseReply).append("\n\n");
                }
                for (int i = 0; i < toolSummaries.size(); i++) {
                    String s = toolSummaries.get(i).trim();
                    if (s.isEmpty()) continue;
                    if (joined.length() > 0) joined.append("\n\n");
                    joined.append(s);
                }
                finalReply = joined.toString().trim();
            } else {
                finalReply = baseReply;
            }

            if (finalReply.isEmpty()) {
                if (plansToAdd.length() > 0) {
                    finalReply = "✅ " + plansToAdd.length() + " plan otomatik oluşturuldu ve alarmları kuruldu!";
                } else if (appActions.length() > 0) {
                    finalReply = "✅ İstediğin işlem uygulandı!";
                } else {
                    finalReply = "Anladım! Benden her türlü plan, program, araştırma, gündem özeti, maç takibi veya YouTube kanal görevi isteyebilirsin.";
                }
            }

            out.put("ok", true);
            out.put("reply", finalReply);
            out.put("aiSource", aiSource);
            out.put("plansToAdd", plansToAdd);
            out.put("appActions", appActions);
            out.put("links", links);
            out.put("trackers", M11TrackerStore.getTrackers(ctx));
            out.put("missionLogs", new JSONArray(M11TrackerStore.getMissionLogsJson(ctx)));
        } catch (Exception e) {
            try {
                out.put("ok", false);
                out.put("reply", "⚠️ M11 geçici bir sorunla karşılaştı: " + e.getMessage());
                out.put("plansToAdd", new JSONArray());
                out.put("appActions", new JSONArray());
                out.put("trackers", M11TrackerStore.getTrackers(ctx));
            } catch (Exception ignored) {}
        }
        return out.toString();
    }

    // Direct 1-tap Mission Creator from the Missions Sub-Tab!
    public static String createMissionDirectly(Context ctx, String type, String query, int minutesBefore) {
        JSONObject out = new JSONObject();
        try {
            if (!OtaUpdateManager.isOnline(ctx)) {
                out.put("ok", false);
                out.put("summary", "📵 Yeni canlı görev başlatmak için internet bağlantısı gerekir.");
                return out.toString();
            }
            String t = type != null ? type.toLowerCase(Locale.ROOT).trim() : "topic";
            String q = query != null ? query.trim() : "";
            if (q.isEmpty() && !"agenda".equals(t)) {
                out.put("ok", false);
                out.put("summary", "Takip edilecek adı veya konuyu yaz.");
                return out.toString();
            }

            JSONObject res;
            if ("youtube".equals(t)) {
                res = executeTrackYouTube(ctx, q);
            } else if ("team".equals(t)) {
                res = executeTrackTeam(ctx, q, minutesBefore > 0 ? minutesBefore : 15);
            } else if ("agenda".equals(t)) {
                res = executeAgendaBriefing(ctx, "Gündemi takip et", q.isEmpty() ? "genel" : q, true);
            } else {
                res = executeTrackTopic(ctx, q, true);
            }

            out.put("ok", res.optBoolean("ok", true));
            out.put("summary", res.optString("summary", res.optString("error", "Görev eklendi!")));
            out.put("plansToAdd", res.optJSONArray("plans") != null ? res.optJSONArray("plans") : new JSONArray());
            out.put("links", res.optJSONArray("links") != null ? res.optJSONArray("links") : new JSONArray());
            out.put("trackers", M11TrackerStore.getTrackers(ctx));
            out.put("missionLogs", new JSONArray(M11TrackerStore.getMissionLogsJson(ctx)));
        } catch (Exception e) {
            try {
                out.put("ok", false);
                out.put("summary", "⚠️ Görev eklenemedi: " + e.getMessage());
            } catch (Exception ignored) {}
        }
        return out.toString();
    }

    // ==================== UPGRADED AGENTIC SYSTEM PROMPT ====================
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
        String mailsSummary = appCtx.optString("mailsSummary", "Yok");
        String trackersSummary = buildTrackersCompactText(ctx);

        return "Sen Meleven Plan uygulamasının son derece zeki, güçlü ve her isteği yerine getiren Türkçe yapay zeka asistanı M11'sin (Gemini Pro kalitesinde).\n"
                + "Şu anki yerel tarih/saat: " + todayIso + " (" + dayName + ") saat " + nowHm + ". Yarın: " + tomIso + ".\n"
                + "Kullanıcının mevcut planları: " + plansSummary + "\n"
                + "Kullanıcının aktif M11 görevleri: " + trackersSummary + "\n"
                + "Kullanıcının son e-postaları: " + mailsSummary + "\n\n"
                + "HER ZAMAN SADECE geçerli bir JSON objesi döndür (kod bloğu dışı açıklama yazma). Şema:\n"
                + "{\n"
                + "  \"reply\": \"Kullanıcıya zeki, kapsamlı, doğal ve anlaşılır Türkçe yanıt\",\n"
                + "  \"actions\": [\n"
                + "    {\"type\": \"ADD_PLAN\", \"title\": \"...\", \"note\": \"...\", \"date\": \"YYYY-MM-DD\", \"times\": [\"HH:MM\"], \"repeat\": \"once|daily|weekdays|custom\", \"weekdays\": [1,3,5], \"cat\": \"personal|urgent|work|shop|habit|note\"},\n"
                + "    {\"type\": \"COMPLETE_PLAN\", \"target\": \"plan başlığı veya id\"},\n"
                + "    {\"type\": \"DELETE_PLAN\", \"target\": \"plan başlığı veya id\"},\n"
                + "    {\"type\": \"RESCHEDULE_PLAN\", \"target\": \"plan başlığı\", \"date\": \"YYYY-MM-DD\", \"times\": [\"HH:MM\"]},\n"
                + "    {\"type\": \"TRACK_TEAM\", \"query\": \"Beşiktaş\", \"minutesBefore\": 15},\n"
                + "    {\"type\": \"TRACK_YOUTUBE\", \"query\": \"Kanal Adı\"},\n"
                + "    {\"type\": \"TRACK_AGENDA\", \"query\": \"genel|ekonomi|spor|teknoloji|dunya|bilim|eglence\"},\n"
                + "    {\"type\": \"GET_AGENDA\", \"query\": \"genel|ekonomi|spor|teknoloji|dunya|bilim|eglence\"},\n"
                + "    {\"type\": \"TRACK_TOPIC\", \"query\": \"Dizi/Oyun/Sınav/Konu\"},\n"
                + "    {\"type\": \"WEB_SEARCH\", \"query\": \"Web arama sorgusu\"},\n"
                + "    {\"type\": \"REMOVE_MISSION\", \"query\": \"Görev adı\"},\n"
                + "    {\"type\": \"LIST_MISSIONS\"},\n"
                + "    {\"type\": \"CHANGE_THEME\", \"color\": \"orange|amber|emerald|aqua|blue|purple|crimson|silver|oled\"},\n"
                + "    {\"type\": \"SYNC_EMAILS\"},\n"
                + "    {\"type\": \"SEND_WATCH_TEST\"}\n"
                + "  ]\n"
                + "}\n\n"
                + "ÖNEMLİ KURALLAR:\n"
                + "1. Kullanıcı aynı mesajda BİRDEN FAZLA şey isterse (örn. hem maç takibi hem YouTube hem hatırlatma hem tema), actions dizisine HEPSİNİ ekle!\n"
                + "2. Kullanıcı program/rutin isterse (örn. 'bana 1 haftalık spor/ders programı yap ve planlarıma ekle'): her gün/saat için gerçek ADD_PLAN objeleri üret ve reply'da özetle!\n"
                + "3. Kullanıcı bir planı sil, tamamla, ertele derse: mevcut planlar listesinden eşleşen başlığı/id'yi alıp DELETE_PLAN / COMPLETE_PLAN / RESCHEDULE_PLAN ekle!\n"
                + "4. Spor takımı maçları -> TRACK_TEAM. YouTube kanalı/yeni video -> TRACK_YOUTUBE. Gündem sorusu -> GET_AGENDA, gündemi sürekli takip -> TRACK_AGENDA. Dizi/oyun/sınav/haber sürekli takip -> TRACK_TOPIC.\n"
                + "5. Güncel web bilgisi, tarih, fiyat, hava durumu, sınav tarihi, çıkış tarihi gerekiyorsa WEB_SEARCH ekle (gerçek internetten araştırılıp cevaplanacak).\n"
                + "6. Genel sohbet, bilgi, çeviri, yazı, tavsiye, kodlama, özetleme sorularında actions=[] bırak ve reply kısmında gerçekten güçlü, detaylı, faydalı Türkçe cevap ver!\n"
                + "7. Türkçe yazım hatalarını ve konuşma dilini (örn. 'beşiktas', 'hatırlar', 'gundem', 'bide', 'yarin') mükemmel anla.";
    }

    private static String buildTrackersCompactText(Context ctx) {
        JSONArray arr = M11TrackerStore.getTrackers(ctx);
        if (arr.length() == 0) return "Yok";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(12, arr.length()); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(o.optString("type")).append(":").append(o.optString("name"))
                    .append(o.optBoolean("enabled", true) ? "" : "(duraklatıldı)");
        }
        return sb.toString();
    }

    // ==================== LLM CALLERS (DIRECT GEMINI 2.5 PRO/FLASH + POLLINATIONS) ====================
    private static String callGemini(String apiKey, String modelId, String systemPrompt, JSONArray history, String userMsg, boolean enableGoogleSearch) {
        HttpURLConnection c = null;
        try {
            JSONObject body = new JSONObject();
            JSONObject sysInstr = new JSONObject();
            sysInstr.put("parts", new JSONArray().put(new JSONObject().put("text", systemPrompt)));
            body.put("systemInstruction", sysInstr);

            JSONArray contents = new JSONArray();
            if (history != null) {
                int start = Math.max(0, history.length() - 12);
                for (int i = start; i < history.length(); i++) {
                    JSONObject h = history.optJSONObject(i);
                    if (h == null) continue;
                    String role = "user".equals(h.optString("role")) ? "user" : "model";
                    String txt = h.optString("text", "").trim();
                    if (txt.isEmpty()) continue;
                    JSONObject turn = new JSONObject();
                    turn.put("role", role);
                    turn.put("parts", new JSONArray().put(new JSONObject().put("text", txt.length() > 450 ? txt.substring(0, 450) : txt)));
                    contents.put(turn);
                }
            }
            contents.put(new JSONObject()
                    .put("role", "user")
                    .put("parts", new JSONArray().put(new JSONObject().put("text", userMsg))));
            body.put("contents", contents);

            if (enableGoogleSearch) {
                // Native Google Search Grounding on Gemini 2.5 Pro & Flash!
                body.put("tools", new JSONArray().put(new JSONObject().put("google_search", new JSONObject())));
            }

            JSONObject genCfg = new JSONObject();
            genCfg.put("temperature", 0.35);
            if (!enableGoogleSearch) {
                genCfg.put("responseMimeType", "application/json");
            }
            body.put("generationConfig", genCfg);

            String endpoint = "https://generativelanguage.googleapis.com/v1beta/models/"
                    + modelId + ":generateContent?key=" + URLEncoder.encode(apiKey, "UTF-8");
            c = (HttpURLConnection) new URL(endpoint).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(12000);
            c.setReadTimeout(30000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (c.getResponseCode() != 200) return null;
            String resp = readStream(c.getInputStream());
            JSONObject j = new JSONObject(resp);
            JSONArray parts = j.getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts");
            StringBuilder full = new StringBuilder();
            for (int i = 0; i < parts.length(); i++) {
                String pt = parts.getJSONObject(i).optString("text", "");
                if (!pt.isEmpty()) full.append(pt);
            }
            return full.length() > 0 ? full.toString() : null;
        } catch (Exception ignored) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String callPollinations(String systemPrompt, JSONArray history, String userMsg) {
        HttpURLConnection c = null;
        try {
            JSONObject body = new JSONObject();
            body.put("model", "openai-fast");
            body.put("temperature", 0.3);

            JSONArray msgs = new JSONArray();
            msgs.put(new JSONObject().put("role", "system").put("content", systemPrompt));
            if (history != null) {
                int start = Math.max(0, history.length() - 10);
                for (int i = start; i < history.length(); i++) {
                    JSONObject h = history.optJSONObject(i);
                    if (h == null) continue;
                    String role = "user".equals(h.optString("role")) ? "user" : "assistant";
                    String txt = h.optString("text", "").trim();
                    if (txt.isEmpty()) continue;
                    msgs.put(new JSONObject().put("role", role).put("content", txt.length() > 420 ? txt.substring(0, 420) : txt));
                }
            }
            msgs.put(new JSONObject().put("role", "user").put("content", userMsg));
            body.put("messages", msgs);

            c = (HttpURLConnection) new URL(POLLINATIONS_URL).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(10000);
            c.setReadTimeout(22000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            c.setRequestProperty("User-Agent", "MelevenPlan/26.0");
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
        try {
            JSONObject fallback = new JSONObject();
            fallback.put("reply", clean);
            fallback.put("actions", new JSONArray());
            return fallback;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static JSONArray normalizeActions(JSONObject decision) {
        JSONArray out = new JSONArray();
        if (decision == null) return out;
        try {
            JSONArray acts = decision.optJSONArray("actions");
            if (acts != null) {
                for (int i = 0; i < acts.length(); i++) {
                    JSONObject o = acts.optJSONObject(i);
                    if (o != null && !o.optString("type", "").isEmpty()) out.put(o);
                }
            }
            // Also support legacy tool / plansToAdd fields cleanly
            String legacyTool = decision.optString("tool", "NONE").toUpperCase(Locale.ROOT).trim();
            if (!"NONE".equals(legacyTool) && !legacyTool.isEmpty()) {
                JSONObject a = new JSONObject();
                a.put("type", "REMOVE_TRACKER".equals(legacyTool) ? "REMOVE_MISSION"
                        : ("LIST_TRACKERS".equals(legacyTool) ? "LIST_MISSIONS" : legacyTool));
                a.put("query", decision.optString("toolQuery", ""));
                a.put("minutesBefore", decision.optInt("minutesBefore", 15));
                out.put(a);
            }
            JSONArray legacyPlans = decision.optJSONArray("plansToAdd");
            if (legacyPlans != null) {
                for (int i = 0; i < legacyPlans.length(); i++) {
                    JSONObject p = legacyPlans.optJSONObject(i);
                    if (p != null) {
                        p.put("type", "ADD_PLAN");
                        out.put(p);
                    }
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static boolean hasActionType(JSONArray actions, String... types) {
        if (actions == null) return false;
        for (int i = 0; i < actions.length(); i++) {
            JSONObject a = actions.optJSONObject(i);
            if (a == null) continue;
            String t = a.optString("type", "").toUpperCase(Locale.ROOT);
            for (String want : types) {
                if (want.equals(t)) return true;
            }
        }
        return false;
    }

    private static JSONArray enforceMissedIntentActions(String msg, JSONArray actions, boolean usedNativeGoogleSearch, boolean online) {
        String low = foldTr(msg);
        try {
            if ((low.contains("gundem") || low.contains("son dakika") || low.contains("bugun ne oldu") || low.contains("haberlerde ne var"))
                    && !hasActionType(actions, "GET_AGENDA", "TRACK_AGENDA")) {
                boolean wantsTrack = low.contains("takip") || low.contains("bildir") || low.contains("haber ver");
                actions.put(new JSONObject()
                        .put("type", wantsTrack ? "TRACK_AGENDA" : "GET_AGENDA")
                        .put("query", detectAgendaCategory(msg)));
            }
            if ((low.contains("youtube") || low.contains("kanal")) && (low.contains("takip") || low.contains("bildir") || low.contains("hatirlat") || low.contains("hatirlar") || low.contains("haber") || low.contains("video"))
                    && !hasActionType(actions, "TRACK_YOUTUBE", "REMOVE_MISSION")) {
                String ch = cleanYouTubeQuery(msg);
                if (!ch.isEmpty()) {
                    actions.put(new JSONObject().put("type", "TRACK_YOUTUBE").put("query", ch));
                }
            }
            if ((low.contains("mac") || low.contains("fikstur")) && !low.contains("gundem")
                    && !hasActionType(actions, "TRACK_TEAM", "REMOVE_MISSION")) {
                String tm = extractTeamFromTurkish(msg);
                if (!tm.isEmpty()) {
                    actions.put(new JSONObject().put("type", "TRACK_TEAM").put("query", tm).put("minutesBefore", 15));
                }
            }
            // If running without native Google Search and user asks a current factual/date/price question -> auto web search!
            if (online && !usedNativeGoogleSearch && actions.length() == 0) {
                if (low.contains("ne zaman") || low.contains("kac tl") || low.contains("hava durumu")
                        || low.contains("sinav tarihi") || low.contains("cikis tarihi") || low.contains("yeni bolum")) {
                    actions.put(new JSONObject().put("type", "WEB_SEARCH").put("query", msg));
                }
            }
        } catch (Exception ignored) {}
        return actions;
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
                // Prefer top-flight professional soccer or basketball league over reserve or college teams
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
            int limit = Math.min(8, fixtures.length());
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
                plan.put("note", "Maç saati: " + kickHm + (minutesBefore > 0 ? (" (" + minutesBefore + " dk önce alarm)") : "") + " · M11 Görevi");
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
            tracker.put("enabled", true);
            tracker.put("note", "Maçtan " + minutesBefore + " dk önce otomatik plan + saat alarmı");
            tracker.put("addedKeys", addedKeys);
            tracker.put("lastCheckedMs", System.currentTimeMillis());
            tracker.put("lastTitle", plans.length() > 0 ? plans.getJSONObject(0).optString("title") : "Yeni fikstür bekleniyor");
            M11TrackerStore.upsertTracker(ctx, tracker);
            M11TrackerStore.appendMissionLog(ctx, "⚽", teamName + " maç görevi eklendi", plans.length() + " yaklaşan maç planlandı");

            String summary;
            if (plans.length() > 0) {
                summary = "⚽ " + teamName + " canlı fikstürü çekildi ve " + plans.length()
                        + " yaklaşan maç planlarına eklendi (maçtan " + minutesBefore + " dk önce telefon + saat alarmlı):\n\n"
                        + lines.toString().trim()
                        + "\n\n🎯 Görevler sekmesine eklendi — yeni maçlar açıklandıkça M11 otomatik planlayacak!";
            } else {
                summary = "🎯 " + teamName + " Görevler sekmesine eklendi! Yeni fikstür açıklandığında M11 otomatik planlayıp bildirecek.";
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
            String raw = "soccer".equalsIgnoreCase(sport) ? httpGet(base + "?fixture=true", 10000) : httpGet(base, 10000);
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

    // ==================== TOOL 2: LIVE YOUTUBE CHANNEL MISSION ====================
    public static JSONObject executeTrackYouTube(Context ctx, String rawChannelQuery) {
        JSONObject res = new JSONObject();
        try {
            String cleanQ = cleanYouTubeQuery(rawChannelQuery);
            String channelId = "";
            String channelTitle = cleanQ;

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
                res.put("summary", "⚠️ \"" + cleanQ + "\" YouTube kanalı bulunamadı. Tam kanal adını veya @kullanıcıadını yazabilir misin?");
                return res;
            }

            JSONArray videos = fetchYouTubeAtomVideos(channelId);
            if (videos.length() > 0) {
                String feedAuthor = videos.getJSONObject(0).optString("author", "");
                if (!feedAuthor.isEmpty()) channelTitle = feedAuthor;
            }

            String latestVidId = videos.length() > 0 ? videos.getJSONObject(0).optString("videoId", "") : "";
            String latestTitle = videos.length() > 0 ? videos.getJSONObject(0).optString("title", "") : "";

            JSONObject tracker = new JSONObject();
            tracker.put("type", "youtube");
            tracker.put("name", channelTitle);
            tracker.put("query", cleanQ);
            tracker.put("externalId", channelId);
            tracker.put("enabled", true);
            tracker.put("note", "Yeni video atınca telefon + akıllı saate anında bildirim");
            tracker.put("lastSeenId", latestVidId);
            tracker.put("lastTitle", latestTitle);
            tracker.put("lastCheckedMs", System.currentTimeMillis());
            M11TrackerStore.upsertTracker(ctx, tracker);
            M11TrackerStore.appendMissionLog(ctx, "📺", channelTitle + " YouTube görevi eklendi", latestTitle);

            JSONArray links = new JSONArray();
            StringBuilder sb = new StringBuilder();
            sb.append("📺 ").append(channelTitle).append(" YouTube görevi eklendi!\n");
            sb.append("🎯 Görevler sekmesinden takip edebilirsin — yeni video atar atmaz telefonuna ve saatine bildirim gelecek.\n");

            if (videos.length() > 0) {
                sb.append("\nSon videoları:\n");
                for (int i = 0; i < Math.min(3, videos.length()); i++) {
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

    // ==================== TOOL 3: LIVE TURKEY AGENDA & BREAKING NEWS ====================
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
                tracker.put("enabled", true);
                tracker.put("note", "Son dakika başlıklarını arka planda izler ve bildirir");
                tracker.put("lastSeenId", topTitle);
                tracker.put("lastTitle", topTitle);
                tracker.put("lastCheckedMs", System.currentTimeMillis());
                M11TrackerStore.upsertTracker(ctx, tracker);
                M11TrackerStore.appendMissionLog(ctx, "🗞️", label + " görevi eklendi", topTitle);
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

            String synthSys = "Sen M11 haber ve gündem asistanısın. Aşağıdaki CANLI " + label.toUpperCase(Locale.ROOT)
                    + " başlıklarından bugün gündemde öne çıkan 5-6 gelişmeyi madde madde, net, objektif, akıcı Türkçe ile özetle.\n"
                    + "SADECE JSON döndür: {\"reply\":\"🗞️ ...\"}\n\nCANLI BAŞLIKLAR:\n" + rawLines;

            String rawLlm = callBestAvailableLlm(ctx, synthSys, originalMsg);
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
                summary = "🎯 " + label + " Görevler sekmesine eklendi — yeni son dakika haberleri bildirim olarak gelecek!\n\n" + summary;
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

    // ==================== TOOL 4: FULL LIVE WEB SEARCH (DUCKDUCKGO + GOOGLE NEWS TR) ====================
    public static JSONObject executeTrackTopic(Context ctx, String query, boolean saveTracker) {
        JSONObject res = new JSONObject();
        try {
            JSONArray news = fetchGoogleNewsTr(query, 5);
            JSONArray web = fetchDuckDuckGoWeb(query, 4);
            String latestKey = news.length() > 0
                    ? news.getJSONObject(0).optString("title", "")
                    : (web.length() > 0 ? web.getJSONObject(0).optString("title", "") : "");

            if (saveTracker) {
                JSONObject tracker = new JSONObject();
                tracker.put("type", "topic");
                tracker.put("name", query);
                tracker.put("query", query);
                tracker.put("externalId", "topic_" + Math.abs(query.toLowerCase(Locale.ROOT).hashCode()));
                tracker.put("enabled", true);
                tracker.put("note", "Web ve haberlerde yeni gelişme oldukça bildirir");
                tracker.put("lastSeenId", latestKey);
                tracker.put("lastTitle", latestKey);
                tracker.put("lastCheckedMs", System.currentTimeMillis());
                M11TrackerStore.upsertTracker(ctx, tracker);
                M11TrackerStore.appendMissionLog(ctx, "🌐", "\"" + query + "\" web görevi eklendi", latestKey);
            }

            JSONArray links = new JSONArray();
            StringBuilder sb = new StringBuilder();
            if (saveTracker) {
                sb.append("🎯 \"").append(query).append("\" Görevler sekmesine eklendi! Yeni gelişme oldukça bildirim göndereceğim.\n");
            }
            if (news.length() > 0) {
                sb.append("\nSon haberler:\n");
                for (int i = 0; i < Math.min(4, news.length()); i++) {
                    JSONObject n = news.getJSONObject(i);
                    sb.append("• ").append(n.optString("title")).append("\n");
                    if (!n.optString("url").isEmpty()) {
                        links.put(new JSONObject().put("label", "📰 " + n.optString("title")).put("url", n.optString("url")));
                    }
                }
            } else if (web.length() > 0) {
                sb.append("\nWeb sonuçları:\n");
                for (int i = 0; i < Math.min(3, web.length()); i++) {
                    JSONObject w = web.getJSONObject(i);
                    sb.append("• ").append(w.optString("title")).append("\n");
                    if (!w.optString("url").isEmpty()) {
                        links.put(new JSONObject().put("label", "🌐 " + w.optString("title")).put("url", w.optString("url")));
                    }
                }
            } else {
                sb.append("Şu an yeni sonuç görünmüyor — gelişme düştüğünde anında bildireceğim.");
            }
            res.put("ok", true);
            res.put("links", links);
            res.put("summary", sb.toString().trim());
        } catch (Exception e) {
            try {
                res.put("ok", false);
                res.put("summary", "⚠️ Web takibi başlatılamadı: " + e.getMessage());
            } catch (Exception ignored) {}
        }
        return res;
    }

    private static JSONObject executeFullWebSearchWithSynthesis(Context ctx, String originalUserMsg, String query) {
        JSONObject out = new JSONObject();
        try {
            JSONArray ddg = fetchDuckDuckGoWeb(query, 6);
            JSONArray news = fetchGoogleNewsTr(query, 4);
            JSONArray links = new JSONArray();
            StringBuilder evidence = new StringBuilder();

            for (int i = 0; i < ddg.length(); i++) {
                JSONObject w = ddg.getJSONObject(i);
                evidence.append("- [WEB] ").append(w.optString("title")).append(": ").append(w.optString("snippet")).append("\n");
                if (links.length() < 4 && !w.optString("url").isEmpty()) {
                    links.put(new JSONObject().put("label", "🌐 " + w.optString("title")).put("url", w.optString("url")));
                }
            }
            for (int i = 0; i < news.length(); i++) {
                JSONObject n = news.getJSONObject(i);
                evidence.append("- [HABER ").append(n.optString("pubDate")).append("] ").append(n.optString("title")).append("\n");
                if (links.length() < 5 && !n.optString("url").isEmpty()) {
                    links.put(new JSONObject().put("label", "📰 " + n.optString("title")).put("url", n.optString("url")));
                }
            }

            if (evidence.length() == 0) {
                out.put("summary", "🌐 \"" + query + "\" için canlı web sonucu bulunamadı.");
                out.put("links", links);
                out.put("plansToAdd", new JSONArray());
                return out;
            }

            Calendar now = Calendar.getInstance();
            String synthSys = "Sen M11 (Gemini Pro seviyesi) asistanısın. Bugün: " + fmtDate(now) + " saat " + fmtHm(now) + ".\n"
                    + "Aşağıdaki GERÇEK CANLI WEB SONUÇLARINA dayanarak kullanıcının sorusunu net, kesin ve anlaşılır Türkçe cevapla.\n"
                    + "Kullanıcı hatırlatma/plan eklemeni istediyse ve web sonuçlarında net tarih/saat varsa plansToAdd içine ekle, yoksa plansToAdd=[] bırak.\n"
                    + "SADECE JSON döndür: {\"reply\":\"...\",\"plansToAdd\":[{\"title\":\"...\",\"note\":\"...\",\"date\":\"YYYY-MM-DD\",\"times\":[\"HH:MM\"],\"repeat\":\"once\",\"cat\":\"personal\"}]}\n\n"
                    + "CANLI WEB SONUÇLARI:\n" + evidence;

            String raw = callBestAvailableLlm(ctx, synthSys, originalUserMsg);
            JSONObject parsed = parseLlmJson(raw);
            if (parsed != null && !parsed.optString("reply", "").trim().isEmpty()) {
                out.put("summary", parsed.optString("reply").trim());
                out.put("plansToAdd", sanitizePlansArray(parsed.optJSONArray("plansToAdd")));
            } else {
                StringBuilder fb = new StringBuilder("🌐 \"" + query + "\" canlı web sonuçları:\n\n");
                for (int i = 0; i < Math.min(4, ddg.length()); i++) {
                    JSONObject w = ddg.getJSONObject(i);
                    fb.append("• ").append(w.optString("title")).append("\n  ").append(w.optString("snippet")).append("\n");
                }
                out.put("summary", fb.toString().trim());
                out.put("plansToAdd", new JSONArray());
            }
            out.put("links", links);
        } catch (Exception e) {
            try {
                out.put("summary", "⚠️ Web araması başarısız: " + e.getMessage());
                out.put("links", new JSONArray());
                out.put("plansToAdd", new JSONArray());
            } catch (Exception ignored) {}
        }
        return out;
    }

    public static JSONArray fetchDuckDuckGoWeb(String query, int limit) {
        JSONArray out = new JSONArray();
        try {
            String url = "https://html.duckduckgo.com/html/?q=" + URLEncoder.encode(query, "UTF-8");
            String html = httpGet(url, 10000);
            Matcher mTitle = Pattern.compile("class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL).matcher(html);
            Matcher mSnip = Pattern.compile("class=\"result__snippet\"[^>]*>(.*?)</a>", Pattern.DOTALL).matcher(html);

            List<String[]> titles = new ArrayList<>();
            while (mTitle.find() && titles.size() < limit) {
                String href = decodeDdgHref(unescapeXml(mTitle.group(1).trim()));
                String t = stripHtml(mTitle.group(2));
                if (!t.isEmpty()) titles.add(new String[]{t, href});
            }
            List<String> snips = new ArrayList<>();
            while (mSnip.find() && snips.size() < limit) {
                snips.add(stripHtml(mSnip.group(1)));
            }
            for (int i = 0; i < titles.size(); i++) {
                JSONObject item = new JSONObject();
                item.put("title", titles.get(i)[0]);
                item.put("url", titles.get(i)[1]);
                item.put("snippet", i < snips.size() ? snips.get(i) : "");
                out.put(item);
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static String decodeDdgHref(String href) {
        try {
            if (href.contains("uddg=")) {
                int idx = href.indexOf("uddg=") + 5;
                int amp = href.indexOf('&', idx);
                String enc = amp > idx ? href.substring(idx, amp) : href.substring(idx);
                return java.net.URLDecoder.decode(enc, "UTF-8");
            }
            if (href.startsWith("//")) return "https:" + href;
            return href;
        } catch (Exception ignored) {
            return href;
        }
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

    private static String callBestAvailableLlm(Context ctx, String systemPrompt, String userMsg) {
        String geminiKey = M11TrackerStore.getGeminiApiKey(ctx);
        if (!geminiKey.isEmpty()) {
            String model = M11TrackerStore.getGeminiModel(ctx);
            String r = callGemini(geminiKey, model, systemPrompt, null, userMsg, false);
            if (r != null) return r;
            if (!M11TrackerStore.MODEL_GEMINI_FLASH.equals(model)) {
                r = callGemini(geminiKey, M11TrackerStore.MODEL_GEMINI_FLASH, systemPrompt, null, userMsg, false);
                if (r != null) return r;
            }
        }
        return callPollinations(systemPrompt, null, userMsg);
    }

    // ==================== BACKGROUND CONTINUOUS MISSION SYNC ====================
    public static String syncAllTrackersInBackground(Context ctx, boolean postAlerts) {
        return syncTrackersFiltered(ctx, null, postAlerts);
    }

    public static String syncSingleTrackerNow(Context ctx, String trackerId) {
        return syncTrackersFiltered(ctx, trackerId, true);
    }

    private static String syncTrackersFiltered(Context ctx, String onlyTrackerId, boolean postAlerts) {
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
                String id = t.optString("id", "");
                if (onlyTrackerId != null && !onlyTrackerId.isEmpty()) {
                    if (!onlyTrackerId.equals(id)) continue;
                } else if (!t.optBoolean("enabled", true)) {
                    continue; // Respect paused missions in background!
                }

                String type = t.optString("type", "");
                t.put("lastCheckedMs", System.currentTimeMillis());
                modified = true;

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
                            M11TrackerStore.appendMissionLog(ctx, "📺", t.optString("name") + " yeni video attı!", latest.optString("title", ""));
                            if (!prev.isEmpty() && postAlerts) {
                                newAlerts++;
                                PlanAlarmReceiver.postOsNotification(
                                        ctx,
                                        "📺 " + t.optString("name", "YouTube"),
                                        "Yeni video: " + latest.optString("title", ""),
                                        0, "sound_vibrate", "chime", "m11_yt_" + vid, false, true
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
                    for (int f = 0; f < Math.min(8, fixtures.length()); f++) {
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
                        plan.put("note", "Maç saati: " + kickHm + " · M11 Otomatik Görev");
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
                        M11TrackerStore.appendMissionLog(ctx, "⚽", "Yeni maç planlandı: " + matchTitle, dateIso + " " + kickHm);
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
                            M11TrackerStore.appendMissionLog(ctx, "🗞️", t.optString("name", "Gündem"), topTitle);
                            if (!prev.isEmpty() && postAlerts) {
                                newAlerts++;
                                PlanAlarmReceiver.postOsNotification(
                                        ctx,
                                        "🗞️ " + t.optString("name", "Son Dakika Gündem"),
                                        topTitle,
                                        0, "sound_vibrate", "chime", "m11_ag_" + Math.abs(topTitle.hashCode()), false, true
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
                            M11TrackerStore.appendMissionLog(ctx, "🌐", t.optString("name"), topTitle);
                            if (!prev.isEmpty() && postAlerts) {
                                newAlerts++;
                                PlanAlarmReceiver.postOsNotification(
                                        ctx,
                                        "🌐 M11 Görev · " + t.optString("name"),
                                        topTitle,
                                        0, "sound_vibrate", "chime", "m11_topic_" + Math.abs(topTitle.hashCode()), false, true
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
            summary.put("missionLogs", new JSONArray(M11TrackerStore.getMissionLogsJson(ctx)));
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

    // ==================== DETERMINISTIC TURKISH NLU FALLBACK ====================
    private static JSONObject runDeterministicTurkishNlu(Context ctx, String msg) {
        JSONObject d = new JSONObject();
        JSONArray acts = new JSONArray();
        try {
            String low = foldTr(msg);
            d.put("actions", acts);

            if (low.contains("gorevlerim") || low.contains("takiplerim") || low.contains("neleri takip")) {
                acts.put(new JSONObject().put("type", "LIST_MISSIONS"));
                return d;
            }
            if ((low.contains("sil") || low.contains("kaldir") || low.contains("iptal")) && (low.contains("takip") || low.contains("gorev"))) {
                String target = msg.replaceAll("(?i)(takibini|takibi|takipten|görevini|gorevini|görevi|gorevi|sil|kaldır|kaldir|iptal|et|çıkar|cikar)", "").trim();
                acts.put(new JSONObject().put("type", "REMOVE_MISSION").put("query", target));
                return d;
            }
            if (low.contains("gundem") || low.contains("son dakika") || low.contains("bugun ne oldu") || low.contains("haberlerde ne var")) {
                boolean wantsTrack = low.contains("takip") || low.contains("bildir") || low.contains("haber ver");
                acts.put(new JSONObject().put("type", wantsTrack ? "TRACK_AGENDA" : "GET_AGENDA").put("query", detectAgendaCategory(msg)));
                return d;
            }
            if (low.contains("youtube") || low.contains("kanal")) {
                acts.put(new JSONObject().put("type", "TRACK_YOUTUBE").put("query", cleanYouTubeQuery(msg)));
                return d;
            }
            if (low.contains("mac") || low.contains("fikstur")) {
                String tm = extractTeamFromTurkish(msg);
                if (!tm.isEmpty()) {
                    acts.put(new JSONObject().put("type", "TRACK_TEAM").put("query", tm).put("minutesBefore", 15));
                    return d;
                }
            }
            if (low.contains("tema")) {
                String col = low.contains("mavi") ? "blue" : (low.contains("mor") ? "purple" : (low.contains("yesil") || low.contains("zumrut") ? "emerald" : (low.contains("kirmizi") || low.contains("kizil") ? "crimson" : (low.contains("oled") ? "oled" : "orange"))));
                acts.put(new JSONObject().put("type", "CHANGE_THEME").put("color", col));
                d.put("reply", "🎨 Tema rengini güncelledim!");
                return d;
            }
            if (low.contains("takip et") || low.contains("gelismeleri") || low.contains("haber ver")) {
                String topic = msg.replaceAll("(?i)(gelişmelerini|gelismelerini|gelişmeleri|gelismeleri|takip et|haber ver|hatırlat|hatirlat|hatırlar|bana|lütfen)", "").trim();
                if (!topic.isEmpty()) {
                    acts.put(new JSONObject().put("type", "TRACK_TOPIC").put("query", topic));
                    return d;
                }
            }

            JSONObject parsedPlan = parseTurkishDirectReminder(msg);
            if (parsedPlan != null) {
                parsedPlan.put("type", "ADD_PLAN");
                acts.put(parsedPlan);
                String tm = parsedPlan.optJSONArray("times") != null && parsedPlan.optJSONArray("times").length() > 0
                        ? parsedPlan.optJSONArray("times").optString(0) : "";
                d.put("reply", "✅ \"" + parsedPlan.optString("title") + "\" için " + parsedPlan.optString("date") + " " + tm + " hatırlatmasını ekledim!");
                return d;
            }

            if (OtaUpdateManager.isOnline(ctx)) {
                acts.put(new JSONObject().put("type", "WEB_SEARCH").put("query", msg));
                return d;
            }

            d.put("reply", "📵 Çevrimdışıyken doğrudan plan ve hatırlatma ekleyebilirim (örn: \"Yarın saat 09:00 ilaç hatırlat\"). İnternet bağlanınca web araması, gündem, maçlar ve YouTube görevleri de tam aktif olur!");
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

            if (times.isEmpty()) {
                Matcher mHm = Pattern.compile("\\b([01]?\\d|2[0-3])[:.]([0-5]\\d)\\b").matcher(low);
                while (mHm.find()) {
                    times.add(String.format(Locale.ROOT, "%02d:%02d", Integer.parseInt(mHm.group(1)), Integer.parseInt(mHm.group(2))));
                    hasTimeSignal = true;
                }
            }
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
    private static void appendLinks(JSONArray dst, JSONArray src) {
        if (dst == null || src == null) return;
        for (int i = 0; i < src.length() && dst.length() < 6; i++) {
            JSONObject o = src.optJSONObject(i);
            if (o != null) dst.put(o);
        }
    }

    private static String iconForType(String type) {
        if ("team".equals(type)) return "⚽";
        if ("youtube".equals(type)) return "📺";
        if ("agenda".equals(type)) return "🗞️";
        return "🌐";
    }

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
        return msg.replaceAll("(?i)(maçlarını|maclarini|maçları|maclari|maçı|maci|maç|mac|fikstürünü|fiksturu|fikstür|hatırlat|hatirlat|hatırlar|takip et|ekle|bana|sadece|takımının|takiminin)", "")
                .replaceAll("['’](ın|in|un|ün|nın|nin|nun|nün)", "")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static String cleanYouTubeQuery(String raw) {
        if (raw == null) return "";
        String s = raw.replaceAll("(?i)(youtube\\s*kanalındaki|youtube\\s*kanalı|youtube\\s*kanali|youtube\\s*kanalını|youtube\\s*kanalini|youtube|kanalındaki|kanalı|kanali|kanalını|kanalini|kanal|videolarını|videolarini|yeni\\s*video\\s*atınca|yeni\\s*video|gelişmelerini|gelismelerini|gelişmeleri|gelismeleri|hatırlat|hatirlat|hatırlar|takip\\s*et|haber\\s*ver|bildir|ekle|bana|veya|lütfen|lutfen)", "")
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
        String[] fmts = {"yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm'Z'", "yyyy-MM-dd'T'HH:mm:ssXXX"};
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

    private static String stripHtml(String s) {
        if (s == null) return "";
        return unescapeXml(s.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim());
    }

    private static String unescapeXml(String s) {
        if (s == null) return "";
        return s.replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&#x27;", "'")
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
