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
            JSONArray plansList = appCtx.optJSONArray("plansList");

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
            JSONArray chatHistory = appCtx.optJSONArray("history");
            if (decision == null) {
                decision = runDeterministicTurkishNlu(ctx, msg, plansList, appCtx);
                aiSource = online ? "M11 Akıllı Motor" : "M11 Çevrimdışı";
            }

            // 3) Normalize legacy single tool/plansToAdd + multi-action array into unified actions list
            JSONArray actions = normalizeActions(decision);
            actions = enforceMissedIntentActions(ctx, msg, actions, usedNativeGoogleSearch, online, plansList, chatHistory, appCtx);

            // 4) Execute EVERY requested action (multi-action supported!)
            JSONArray plansToAdd = new JSONArray();
            JSONArray appActions = new JSONArray(); // COMPLETE_PLAN, DELETE_PLAN, RESCHEDULE_PLAN, CHANGE_THEME, SYNC_EMAILS, SEND_WATCH_TEST
            JSONArray links = new JSONArray();
            JSONArray mailItems = new JSONArray();
            List<String> toolSummaries = new ArrayList<>();
            boolean replaceReplyWithTool = false;
            boolean emailsChanged = false;
            boolean notifsChanged = false;
            boolean memoriesChanged = false;

            for (int i = 0; i < actions.length(); i++) {
                JSONObject act = actions.optJSONObject(i);
                if (act == null) continue;
                String type = act.optString("type", "").toUpperCase(Locale.ROOT).trim();
                String query = act.optString("query", act.optString("target", "")).trim();
                int minsBefore = extractMinutesBeforeFromTurkish(msg);
                if (minsBefore == 0 && act.has("minutesBefore") && (foldTr(msg).contains("once") || foldTr(msg).contains("erken"))) {
                    minsBefore = act.optInt("minutesBefore", 0);
                }
                if (minsBefore < 0 || minsBefore > 180) minsBefore = 0;
                int msgAutoDelMin = extractAutoDeleteAfterMinutes(msg);
                int actAutoDelMin = act.has("autoDeleteAfterMin") ? act.optInt("autoDeleteAfterMin", -1)
                        : (act.optBoolean("autoDelete", false) ? 0 : -1);
                int effAutoDelMin = msgAutoDelMin >= 0 ? msgAutoDelMin : actAutoDelMin;

                if ("ADD_PLAN".equals(type)) {
                    JSONArray one = sanitizePlansArray(new JSONArray().put(act), msg);
                    for (int k = 0; k < one.length(); k++) plansToAdd.put(one.optJSONObject(k));
                } else if ("EDIT_PLAN".equals(type) || "RESCHEDULE_PLAN".equals(type)) {
                    sanitizeEditOrRescheduleAction(act, msg, plansList);
                    appActions.put(act);
                } else if ("COMPLETE_PLAN".equals(type)
                        || "DELETE_PLAN".equals(type) || "CLEAR_PLANS".equals(type)
                        || "DUPLICATE_PLAN".equals(type) || "MOVE_OVERDUE".equals(type)
                        || "LIST_TRASH".equals(type)
                        || "UNDO_DELETE".equals(type)
                        || "EMPTY_TRASH".equals(type) || "OPEN_COMPOSER".equals(type)
                        || "NAVIGATE_TAB".equals(type) || "JUMP_DATE".equals(type)
                        || "CHANGE_THEME".equals(type) || "SET_APP_PREF".equals(type)
                        || "SYNC_EMAILS".equals(type) || "OPEN_EMAIL".equals(type)
                        || "SEND_WATCH_TEST".equals(type) || "CONNECT_WATCH".equals(type)
                        || "TOGGLE_WATCH_BRIDGE".equals(type) || "SYNC_GOOGLE_CALENDAR".equals(type)
                        || "CHECK_UPDATE".equals(type) || "EXPORT_BACKUP".equals(type)
                        || "CLEAR_CHAT".equals(type)) {
                    appActions.put(act);
                } else if ("DAILY_BRIEFING".equals(type)) {
                    String bScope = optCleanStr(act, "scope").toLowerCase(Locale.ROOT);
                    if (bScope.isEmpty()) bScope = "today";
                    toolSummaries.add(executeDailyBriefing(ctx, bScope, plansList, appCtx));
                    replaceReplyWithTool = true;
                } else if ("SEARCH_PLANS".equals(type)) {
                    String sDate = optCleanStr(act, "date");
                    String sFilter = optCleanStr(act, "filter").toLowerCase(Locale.ROOT);
                    toolSummaries.add(executeSearchPlans(query, sDate, sFilter, plansList));
                    replaceReplyWithTool = true;
                } else if ("PLAN_STATS".equals(type)) {
                    toolSummaries.add(executePlanStats(ctx, plansList, appCtx));
                    replaceReplyWithTool = true;
                } else if ("LIVE_WEATHER".equals(type)) {
                    if (!online) {
                        toolSummaries.add("📵 Canlı hava durumu için internet bağlantısı gerekir.");
                    } else {
                        String city = optCleanStr(act, "city");
                        if (city.isEmpty()) city = query;
                        toolSummaries.add(executeLiveWeather(ctx, city));
                    }
                    replaceReplyWithTool = true;
                } else if ("LIVE_FINANCE".equals(type)) {
                    if (!online) {
                        toolSummaries.add("📵 Canlı döviz, altın ve kripto fiyatları için internet bağlantısı gerekir.");
                    } else {
                        toolSummaries.add(executeLiveFinance(ctx, msg, query));
                    }
                    replaceReplyWithTool = true;
                } else if ("QUICK_TIMER".equals(type)) {
                    int tMins = Math.max(1, Math.min(720, act.optInt("minutes", 5)));
                    String tLabel = optCleanStr(act, "label");
                    JSONObject timerPlan = buildQuickTimerPlan(tMins, tLabel);
                    if (timerPlan != null) {
                        plansToAdd.put(timerPlan);
                        String hm = timerPlan.optJSONArray("times") != null ? timerPlan.optJSONArray("times").optString(0, "") : "";
                        toolSummaries.add("⏱️ " + timerPlan.optString("title") + " başlatıldı! Saat " + hm + "'de telefon ve saatte çalacak, süresi geçince otomatik silinecek.");
                        replaceReplyWithTool = true;
                    }
                } else if ("QUICK_UTILITY".equals(type)) {
                    String utilRes = executeQuickUtility(msg, optCleanStr(act, "kind"));
                    if (!utilRes.isEmpty()) {
                        toolSummaries.add(utilRes);
                        replaceReplyWithTool = true;
                    }
                } else if ("SHOW_COMMANDS_HELP".equals(type)) {
                    toolSummaries.add(buildCommandsHelpText());
                    replaceReplyWithTool = true;
                } else if ("LIFE_CMD".equals(type)) {
                    String lRep = act.optString("reply", "").trim();
                    if (!lRep.isEmpty()) toolSummaries.add(lRep);
                    JSONArray lp = act.optJSONArray("plansToAdd");
                    if (lp != null) {
                        for (int k = 0; k < lp.length(); k++) plansToAdd.put(lp.optJSONObject(k));
                    }
                    appendLinks(links, act.optJSONArray("links"));
                    replaceReplyWithTool = true;
                } else if ("SAVE_MEMORY".equals(type)) {
                    JSONObject mRes = executeSaveMemory(ctx,
                            optCleanStr(act, "key"),
                            optCleanStr(act, "label"),
                            optCleanStr(act, "value"),
                            optCleanStr(act, "category"));
                    toolSummaries.add(mRes.optString("summary", ""));
                    if (mRes.optBoolean("ok", false)) memoriesChanged = true;
                    replaceReplyWithTool = true;
                } else if ("QUERY_MEMORY".equals(type)) {
                    String mq = optCleanStr(act, "query");
                    String mk = optCleanStr(act, "key");
                    toolSummaries.add(executeQueryMemory(ctx, mk, mq));
                    replaceReplyWithTool = true;
                } else if ("DELETE_MEMORY".equals(type)) {
                    String mScope = optCleanStr(act, "scope").toLowerCase(Locale.ROOT);
                    String mq = optCleanStr(act, "query");
                    if (mq.isEmpty()) mq = optCleanStr(act, "key");
                    JSONObject dRes = executeDeleteMemory(ctx, mScope, mq);
                    toolSummaries.add(dRes.optString("summary", ""));
                    if (dRes.optBoolean("changed", false)) memoriesChanged = true;
                    replaceReplyWithTool = true;
                } else if ("GET_X_TRENDS".equals(type)) {
                    if (!online) {
                        toolSummaries.add("📵 Canlı X (Twitter) gündemi için internet bağlantısı gerekir.");
                    } else {
                        String reg = optCleanStr(act, "region").toLowerCase(Locale.ROOT);
                        if (reg.isEmpty()) reg = foldTr(msg).contains("dunya") ? "world" : "turkey";
                        JSONObject xTr = executeGetXTrends(ctx, msg, reg);
                        toolSummaries.add(xTr.optString("summary", ""));
                        appendLinks(links, xTr.optJSONArray("links"));
                    }
                    replaceReplyWithTool = true;
                } else if ("CHECK_X_ACCOUNT".equals(type)) {
                    if (!online) {
                        toolSummaries.add("📵 X (Twitter) hesap gelişmelerini kontrol etmek için internet bağlantısı gerekir.");
                    } else {
                        String xHandle = optCleanStr(act, "handle");
                        if (xHandle.isEmpty()) xHandle = query;
                        JSONObject xRes = executeCheckXAccount(ctx, msg, xHandle, act.optBoolean("useOwn", false));
                        toolSummaries.add(xRes.optString("summary", ""));
                        appendLinks(links, xRes.optJSONArray("links"));
                        if (xRes.optBoolean("emailsChanged", false)) emailsChanged = true;
                    }
                    replaceReplyWithTool = true;
                } else if ("TRACK_X".equals(type)) {
                    if (!online) {
                        toolSummaries.add("📵 X (Twitter) hesap takibi başlatmak için internet bağlantısı gerekir.");
                    } else {
                        String xHandle = optCleanStr(act, "handle");
                        if (xHandle.isEmpty()) xHandle = query;
                        JSONObject xTrk = executeTrackX(ctx, msg, xHandle);
                        toolSummaries.add(xTrk.optString("summary", ""));
                        appendLinks(links, xTrk.optJSONArray("links"));
                    }
                    replaceReplyWithTool = true;
                } else if ("TOGGLE_MISSION".equals(type) && !query.isEmpty()) {
                    JSONObject tRes = executeToggleMission(ctx, query, act.has("enabled") ? act.optBoolean("enabled") : null);
                    toolSummaries.add(tRes.optString("summary", ""));
                    replaceReplyWithTool = true;
                } else if ("SYNC_MISSIONS".equals(type)) {
                    if (!online) {
                        toolSummaries.add("📵 Görevleri taramak için internet bağlantısı gerekir.");
                    } else {
                        String sr = syncAllTrackersInBackground(ctx, false);
                        JSONObject sj = new JSONObject(sr);
                        int tot = sj.optInt("newMatchesAdded", 0) + sj.optInt("newAlerts", 0);
                        toolSummaries.add(tot > 0
                                ? ("🔄 Tüm görevler tarandı: " + tot + " yeni güncelleme bulundu!")
                                : ("✅ Tüm M11 görevleri (" + sj.optInt("trackerCount", 0) + ") canlı tarandı ve güncel."));
                    }
                    replaceReplyWithTool = true;
                } else if ("CLEAR_MISSION_LOGS".equals(type)) {
                    M11TrackerStore.clearMissionLogs(ctx);
                    toolSummaries.add("🗑️ M11 görev geçmişi temizlendi.");
                    replaceReplyWithTool = true;
                } else if ("SET_EMAIL_INTERVAL".equals(type)) {
                    int mins = act.optInt("minutes", 15);
                    if (mins != 5 && mins != 15 && mins != 30 && mins != 60) mins = mins <= 10 ? 5 : (mins <= 22 ? 15 : (mins <= 45 ? 30 : 60));
                    EmailSyncReceiver.setIntervalMinutes(ctx, mins);
                    appActions.put(new JSONObject().put("type", "REFRESH_EMAIL_INTERVAL").put("minutes", mins));
                    toolSummaries.add("📧 Arka plan e-posta kontrol aralığı " + mins + " dakika olarak ayarlandı.");
                    replaceReplyWithTool = true;
                } else if ("CHECK_NOTIFICATIONS".equals(type)) {
                    toolSummaries.add(executeCheckNotifications(ctx, query));
                    replaceReplyWithTool = true;
                } else if ("CLEAR_NOTIFICATIONS".equals(type)) {
                    String trg = act.optString("target", "all").toLowerCase(Locale.ROOT);
                    if ("google".equals(trg)) {
                        GoogleAccountManager.clearGoogleNotifications(ctx);
                        toolSummaries.add("🗑️ Google bildirimleri temizlendi.");
                    } else if ("vault".equals(trg)) {
                        NotificationVaultStore.clearAll(ctx);
                        toolSummaries.add("🗑️ 7 günlük bildirim kasası temizlendi.");
                    } else {
                        NotificationVaultStore.clearAll(ctx);
                        GoogleAccountManager.clearGoogleNotifications(ctx);
                        toolSummaries.add("🗑️ Tüm bildirimler ve 7 günlük bildirim kasası temizlendi.");
                    }
                    notifsChanged = true;
                    replaceReplyWithTool = true;
                } else if ("CHECK_WATCH_STATUS".equals(type)) {
                    toolSummaries.add(executeCheckWatchStatus(ctx));
                    replaceReplyWithTool = true;
                } else if ("CHECK_EMAILS".equals(type)) {
                    String filter = act.optString("filter", "all");
                    boolean refresh = act.optBoolean("refresh", true);
                    JSONObject emRes = executeCheckEmails(ctx, msg, filter, refresh);
                    toolSummaries.add(emRes.optString("summary", ""));
                    appendMailItems(mailItems, emRes.optJSONArray("mailItems"));
                    if (emRes.optBoolean("emailsChanged", false)) emailsChanged = true;
                    replaceReplyWithTool = true;
                } else if ("SEARCH_EMAILS".equals(type)) {
                    JSONObject emRes = executeSearchEmails(ctx, msg, query);
                    toolSummaries.add(emRes.optString("summary", ""));
                    appendMailItems(mailItems, emRes.optJSONArray("mailItems"));
                    if (emRes.optBoolean("emailsChanged", false)) emailsChanged = true;
                    JSONArray ep = sanitizePlansArray(emRes.optJSONArray("plansToAdd"));
                    for (int k = 0; k < ep.length(); k++) plansToAdd.put(ep.optJSONObject(k));
                    replaceReplyWithTool = true;
                } else if ("READ_EMAIL".equals(type)) {
                    boolean extractPlan = act.optBoolean("extractPlan", false);
                    JSONObject emRes = executeReadEmail(ctx, msg, query, extractPlan);
                    toolSummaries.add(emRes.optString("summary", ""));
                    appendMailItems(mailItems, emRes.optJSONArray("mailItems"));
                    if (emRes.optBoolean("emailsChanged", false)) emailsChanged = true;
                    JSONArray ep = sanitizePlansArray(emRes.optJSONArray("plansToAdd"));
                    for (int k = 0; k < ep.length(); k++) plansToAdd.put(ep.optJSONObject(k));
                    replaceReplyWithTool = true;
                } else if ("MARK_EMAIL_READ".equals(type)) {
                    boolean seen = act.optBoolean("seen", true);
                    JSONObject emRes = executeMarkEmailRead(ctx, query, seen);
                    toolSummaries.add(emRes.optString("summary", ""));
                    if (emRes.optBoolean("emailsChanged", false)) emailsChanged = true;
                    replaceReplyWithTool = true;
                } else if ("DELETE_EMAIL".equals(type)) {
                    JSONObject emRes = executeDeleteEmail(ctx, query);
                    toolSummaries.add(emRes.optString("summary", ""));
                    if (emRes.optBoolean("emailsChanged", false)) emailsChanged = true;
                    replaceReplyWithTool = true;
                } else if ("TRACK_EMAIL".equals(type)) {
                    boolean autoPlan = act.optBoolean("autoCreatePlan", false)
                            || foldTr(msg).contains("hatirlatma ekle") || foldTr(msg).contains("plan ekle");
                    JSONObject emTrk = executeTrackEmail(ctx, query, autoPlan, effAutoDelMin);
                    toolSummaries.add(emTrk.optString("summary", ""));
                    if (emTrk.optBoolean("emailsChanged", false)) emailsChanged = true;
                    replaceReplyWithTool = true;
                } else if ("TRACK_TEAM".equals(type) && !query.isEmpty()) {
                    if (!online) {
                        toolSummaries.add("📵 Maç fikstürü için internet bağlantısı gerekir.");
                    } else {
                        String compFilter = optCleanStr(act, "competitionFilter");
                        if (compFilter.isEmpty()) compFilter = optCleanStr(act, "scope");
                        if (compFilter.isEmpty()) compFilter = detectCompetitionFilter(msg);
                        JSONObject teamRes = executeTrackTeam(ctx, query, minsBefore, compFilter, effAutoDelMin);
                        if (teamRes.optBoolean("ok")) {
                            JSONArray mp = teamRes.optJSONArray("plans");
                            if (mp != null) {
                                for (int k = 0; k < mp.length(); k++) plansToAdd.put(mp.optJSONObject(k));
                            }
                            toolSummaries.add(teamRes.optString("summary", ""));
                            replaceReplyWithTool = true;
                        } else {
                            JSONObject fb = executeTrackTopic(ctx, query + " maçı", true, effAutoDelMin, msg);
                            JSONArray fp = fb.optJSONArray("plans");
                            if (fp != null) {
                                for (int k = 0; k < fp.length(); k++) plansToAdd.put(fp.optJSONObject(k));
                            }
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
                        JSONObject tpRes = executeTrackTopic(ctx, query, true, effAutoDelMin, msg);
                        JSONArray tpPlans = tpRes.optJSONArray("plans");
                        if (tpPlans != null) {
                            for (int k = 0; k < tpPlans.length(); k++) plansToAdd.put(tpPlans.optJSONObject(k));
                        }
                        toolSummaries.add(tpRes.optString("summary", ""));
                        appendLinks(links, tpRes.optJSONArray("links"));
                        replaceReplyWithTool = true;
                    }
                } else if ("WEB_SEARCH".equals(type) && !query.isEmpty()) {
                    if (!online) {
                        toolSummaries.add("📵 Web araması için internet bağlantısı gerekir.");
                    } else {
                        JSONObject sr = executeFullWebSearchWithSynthesis(ctx, msg, query, effAutoDelMin);
                        toolSummaries.add(sr.optString("summary", ""));
                        appendLinks(links, sr.optJSONArray("links"));
                        JSONArray ep = sanitizePlansArray(sr.optJSONArray("plansToAdd"), msg);
                        for (int k = 0; k < ep.length(); k++) plansToAdd.put(ep.optJSONObject(k));
                        replaceReplyWithTool = true;
                    }
                } else if ("REMOVE_MISSION".equals(type)) {
                    String scope = act.optString("scope", "match").toLowerCase(Locale.ROOT).trim();
                    String qf = foldTr(query);
                    if ("all".equals(scope) || "all".equals(qf) || "hepsi".equals(qf) || "tumu".equals(qf) || "tum".equals(qf) || "butun".equals(qf)) {
                        int cnt = M11TrackerStore.clearAllTrackers(ctx);
                        toolSummaries.add(cnt > 0
                                ? ("🗑️ Tüm M11 görevleri (" + cnt + " adet) kaldırıldı.")
                                : "ℹ️ Kaldırılacak aktif bir M11 görevin yok.");
                    } else if ("latest".equals(scope) || "last_added".equals(scope) || query.isEmpty() || isContextualPlanRef(qf)) {
                        String removedName = M11TrackerStore.removeLastAddedTracker(ctx);
                        toolSummaries.add(removedName != null
                                ? ("🗑️ Son eklenen M11 görevi kaldırıldı: " + removedName)
                                : "ℹ️ Kaldırılacak aktif bir M11 görevin yok.");
                    } else {
                        List<String> removedList = M11TrackerStore.removeTrackerBySmartQuery(ctx, query);
                        if (!removedList.isEmpty()) {
                            toolSummaries.add("🗑️ Görev kaldırıldı: " + String.join(", ", removedList));
                        } else {
                            toolSummaries.add("⚠️ \"" + query + "\" adında aktif bir M11 görevi bulunamadı.");
                        }
                    }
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
            // If we executed a concrete plan action (delete/clear/edit/reschedule/complete/undo), NEVER show a lazy LLM reply asking "hangi hatırlatma / ismini söyle"!
            if (appActions.length() > 0 && hasActionType(appActions, "DELETE_PLAN", "CLEAR_PLANS", "EDIT_PLAN", "RESCHEDULE_PLAN", "COMPLETE_PLAN", "UNDO_DELETE")) {
                String rLow = foldTr(baseReply);
                if (baseReply.contains("?") || rLow.contains("ismini") || rLow.contains("hangi hatirlatma") || rLow.contains("hangi plan")
                        || rLow.contains("hangisini") || rLow.contains("belirtir misin") || rLow.contains("adini yaz")
                        || rLow.contains("adini soyle") || rLow.contains("uygulaniyor") || rLow.contains("saat kac")
                        || rLow.contains("yeni bir hatirlatma ekle")) {
                    baseReply = "";
                }
            }
            // If we added reminder(s), NEVER show a lazy LLM follow-up asking for missing time/date/title or saying composer opened!
            if (plansToAdd.length() > 0 && !baseReply.isEmpty()) {
                String rLow = foldTr(baseReply);
                if (baseReply.contains("?") || rLow.contains("saat kac") || rLow.contains("hangi saat")
                        || rLow.contains("hangi tarih") || rLow.contains("hangi gun") || rLow.contains("ne zaman")
                        || rLow.contains("konusu ne") || rLow.contains("adini") || rLow.contains("ismini")
                        || rLow.contains("belirt") || rLow.contains("eksik") || rLow.contains("ekranini ac")
                        || rLow.contains("formu ac") || rLow.contains("saat ve tarih") || rLow.contains("detay")) {
                    baseReply = "";
                }
            }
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
                if (plansToAdd.length() == 1) {
                    JSONObject fp = plansToAdd.optJSONObject(0);
                    String ft = fp != null ? fp.optString("title", "Hatırlatma") : "Hatırlatma";
                    String fd = fp != null ? fp.optString("date", "") : "";
                    JSONArray fts = fp != null ? fp.optJSONArray("times") : null;
                    String ftm = (fts != null && fts.length() > 0) ? fts.optString(0, "") : "";
                    finalReply = "✅ \"" + ft + "\" hatırlatmasını ekledim (" + fd
                            + (ftm.isEmpty() ? " · Saatsiz" : (" · " + ftm))
                            + "). İstersen adını, tarihini veya saatini değiştirmemi söyleyebilirsin!";
                } else if (plansToAdd.length() > 1) {
                    finalReply = "✅ " + plansToAdd.length() + " plan otomatik oluşturuldu ve alarmları kuruldu!";
                } else if (appActions.length() > 0) {
                    finalReply = ""; // JS will generate exact truthful action summary (e.g. deleted titles, edited time, undo restored)
                } else {
                    finalReply = "Anladım! Benden her türlü plan, program, düzenleme, silme, e-posta, saat, tema, araştırma, gündem veya görev isteyebilirsin.";
                }
            }

            out.put("ok", true);
            out.put("reply", finalReply);
            out.put("aiSource", aiSource);
            out.put("plansToAdd", plansToAdd);
            out.put("appActions", appActions);
            out.put("links", links);
            out.put("mailItems", mailItems);
            out.put("emailsChanged", emailsChanged);
            out.put("notifsChanged", notifsChanged);
            out.put("memoriesChanged", memoriesChanged);
            out.put("memories", M11TrackerStore.getMemories(ctx));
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
        return createMissionDirectlyV2(ctx, type, query, "all", -1);
    }

    public static String createMissionDirectlyV2(Context ctx, String type, String query, String scopeFilter, int autoDeleteAfterMin) {
        JSONObject out = new JSONObject();
        try {
            if (!OtaUpdateManager.isOnline(ctx)) {
                out.put("ok", false);
                out.put("summary", "📵 Yeni canlı görev başlatmak için internet bağlantısı gerekir.");
                return out.toString();
            }
            String t = type != null ? type.toLowerCase(Locale.ROOT).trim() : "topic";
            String q = query != null ? query.trim() : "";
            if (q.isEmpty() && !"agenda".equals(t) && !"email".equals(t) && !"x".equals(t) && !"twitter".equals(t)) {
                out.put("ok", false);
                out.put("summary", "Takip edilecek adı veya konuyu yaz.");
                return out.toString();
            }

            String effScope = (scopeFilter != null && !scopeFilter.trim().isEmpty()) ? scopeFilter.trim() : detectCompetitionFilter(q);
            int effAutoDel = autoDeleteAfterMin >= 0 ? autoDeleteAfterMin : extractAutoDeleteAfterMinutes(q);

            JSONObject res;
            if ("email".equals(t)) {
                res = executeTrackEmail(ctx, q.isEmpty() ? "all" : q, false, effAutoDel);
            } else if ("x".equals(t) || "twitter".equals(t)) {
                res = executeTrackX(ctx, q, q);
            } else if ("youtube".equals(t)) {
                res = executeTrackYouTube(ctx, q);
            } else if ("team".equals(t)) {
                res = executeTrackTeam(ctx, q, extractMinutesBeforeFromTurkish(q), effScope, effAutoDel);
            } else if ("agenda".equals(t)) {
                res = executeAgendaBriefing(ctx, "Gündemi takip et", q.isEmpty() ? "genel" : q, true);
            } else {
                res = executeTrackTopic(ctx, q, true, effAutoDel, q);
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
        Calendar def15 = (Calendar) now.clone();
        def15.add(Calendar.MINUTE, 15);
        String defTodayIso = fmtDate(def15);
        String defTodayHm = fmtHm(def15);

        String plansSummary = appCtx.optString("plansSummary", "Yok");
        String lastAddedSummary = appCtx.optString("lastAddedSummary", "Yok");
        int trashCount = appCtx.optInt("trashCount", 0);
        String mailsSummary = buildEmailsCompactContext(ctx, appCtx);
        String trackersSummary = buildTrackersCompactText(ctx);
        JSONObject lastTrk = M11TrackerStore.getLastAddedTracker(ctx);
        String lastMissionSummary = lastTrk != null
                ? ("[id=" + lastTrk.optString("id") + "] " + lastTrk.optString("type") + ": " + lastTrk.optString("name"))
                : "Yok";
        String watchSummary = buildWatchCompactText(ctx);
        String memoriesSummary = M11TrackerStore.buildMemoriesCompactText(ctx);

        return "Sen Meleven Plan uygulamasının amiral gemisi zekasına sahip (Gemini Pro / derin akıl yürütmeli) üst düzey Türkçe yapay zeka işletim asistanı M11'sin.\n"
                + "Şu anki yerel tarih/saat: " + todayIso + " (" + dayName + ") saat " + nowHm + ". Yarın: " + tomIso + ".\n"
                + "KULLANICININ SANA ÖĞRETTİĞİ KİŞİSEL HAFIZA (SADECE kullanıcı 'benim hesabım / şehrim / takımım' dediğinde veya başka isim vermediğinde varsayılan kullan! Kullanıcı başka bir hesap, şehir, takım veya kişi belirtirse HER ZAMAN o an belirttiğini kullan, ASLA hafızadaki varsayılanı zorlama!):\n" + memoriesSummary + "\n"
                + "SON EKLENEN PLAN(LAR) (Kullanıcı 'az önce eklediğimiz hatırlatmayı / planı / onu sil' derse): " + lastAddedSummary + "\n"
                + "SON EKLENEN M11 GÖREVİ (Kullanıcı 'az önce eklediğin görevi / takibi sil' derse REMOVE_MISSION scope:'latest' kullan, ASLA DELETE_PLAN KULLANMA!): " + lastMissionSummary + "\n"
                + "Kullanıcının mevcut planları (" + appCtx.optInt("plansCount", 0) + " adet): " + plansSummary + "\n"
                + "Çöp kutusundaki geri alınabilir plan sayısı: " + trashCount + "\n"
                + "Akıllı saat durumu: " + watchSummary + "\n"
                + "Aktif M11 görevleri: " + trackersSummary + "\n"
                + "Uygulama içi e-posta gelen kutusu:\n" + mailsSummary + "\n\n"
                + "HER ZAMAN SADECE geçerli bir JSON objesi döndür (kod bloğu dışı metin yazma). Önce `thought` alanında adım adım düşün, sonra kesin `actions` üret, sonra keskin/zeki Türkçe `reply` yaz:\n"
                + "{\n"
                + "  \"thought\": \"Kısa içsel akıl yürütme (kullanıcıya gösterilmez)\",\n"
                + "  \"reply\": \"Doğal, net, keskin zekalı, gereksiz soru sormayan Türkçe yanıt\",\n"
                + "  \"actions\": [\n"
                + "    {\"type\": \"ADD_PLAN\", \"title\": \"...\", \"note\": \"...\", \"date\": \"YYYY-MM-DD\", \"times\": [\"HH:MM\"], \"repeat\": \"once|daily|weekdays|custom\", \"weekdays\": [1,3,5], \"cat\": \"personal|urgent|work|shop|habit|note\", \"tone\": \"chime|bell|pulse|urgent\", \"sendToWatch\": true, \"autoDelete\": false, \"autoDeleteAfterMin\": -1},\n"
                + "    {\"type\": \"EDIT_PLAN\", \"target\": \"mevcut plan id, başlık veya toplu filtre\", \"matchDate\": \"YYYY-MM-DD\", \"scope\": \"match|last_added|latest|all|today|tomorrow|date|category\", \"catFilter\": \"\", \"allMatches\": false, \"newTitle\": \"...\", \"note\": \"...\", \"appendNote\": \"...\", \"clearNote\": false, \"date\": \"YYYY-MM-DD\", \"times\": [\"HH:MM\"], \"snoozeMinutes\": 0, \"hasAlarm\": true, \"repeat\": \"once|daily|weekdays|custom\", \"weekdays\": [1,3,5], \"cat\": \"...\", \"tone\": \"chime|bell|pulse|urgent\", \"sendToWatch\": true, \"autoDelete\": false, \"autoDeleteAfterMin\": -1},\n"
                + "    {\"type\": \"RESCHEDULE_PLAN\", \"target\": \"mevcut plan id veya başlık\", \"matchDate\": \"YYYY-MM-DD\", \"scope\": \"match|last_added|latest\", \"date\": \"YYYY-MM-DD\", \"times\": [\"HH:MM\"], \"snoozeMinutes\": 0},\n"
                + "    {\"type\": \"COMPLETE_PLAN\", \"target\": \"id veya başlık\", \"scope\": \"last_added|latest|match|today_all\", \"done\": true},\n"
                + "    {\"type\": \"DELETE_PLAN\", \"target\": \"id veya başlık\", \"scope\": \"last_added|latest|match\", \"allMatches\": false},\n"
                + "    {\"type\": \"CLEAR_PLANS\", \"scope\": \"all|today|tomorrow|done|date|category\", \"date\": \"YYYY-MM-DD\", \"cat\": \"shop|note|habit|work|urgent|personal\"},\n"
                + "    {\"type\": \"UNDO_DELETE\", \"target\": \"last|all|plan başlığı\"},\n"
                + "    {\"type\": \"EMPTY_TRASH\"},\n"
                + "    {\"type\": \"OPEN_COMPOSER\", \"title\": \"\", \"cat\": \"personal\"},\n"
                + "    {\"type\": \"NAVIGATE_TAB\", \"tab\": \"today|all|m11|missions|mail|notifs|settings\", \"filter\": \"all|timed|urgent|work|shop|habit|note|done\"},\n"
                + "    {\"type\": \"JUMP_DATE\", \"date\": \"YYYY-MM-DD\"},\n"
                + "    {\"type\": \"CHECK_EMAILS\", \"filter\": \"all|unread|important|today\", \"refresh\": true},\n"
                + "    {\"type\": \"SEARCH_EMAILS\", \"query\": \"gönderen/konu/kod\"},\n"
                + "    {\"type\": \"READ_EMAIL\", \"query\": \"gönderen/konu veya son\", \"extractPlan\": false},\n"
                + "    {\"type\": \"OPEN_EMAIL\", \"query\": \"gönderen/konu veya son\"},\n"
                + "    {\"type\": \"MARK_EMAIL_READ\", \"query\": \"all veya gönderen/konu\", \"seen\": true},\n"
                + "    {\"type\": \"DELETE_EMAIL\", \"query\": \"gönderen/konu veya son\"},\n"
                + "    {\"type\": \"SET_EMAIL_INTERVAL\", \"minutes\": 15},\n"
                + "    {\"type\": \"CHECK_NOTIFICATIONS\", \"query\": \"\"},\n"
                + "    {\"type\": \"CLEAR_NOTIFICATIONS\", \"target\": \"all|vault|google\"},\n"
                + "    {\"type\": \"SYNC_GOOGLE_CALENDAR\"},\n"
                + "    {\"type\": \"CHECK_WATCH_STATUS\"},\n"
                + "    {\"type\": \"CONNECT_WATCH\"},\n"
                + "    {\"type\": \"TOGGLE_WATCH_BRIDGE\", \"enabled\": true, \"googleForward\": true},\n"
                + "    {\"type\": \"SEND_WATCH_TEST\"},\n"
                + "    {\"type\": \"TRACK_TEAM\", \"query\": \"Beşiktaş\", \"competitionFilter\": \"all|league|europe|champions|europa|conference|cup|friendly\", \"minutesBefore\": 0, \"autoDeleteAfterMin\": -1},\n"
                + "    {\"type\": \"TRACK_EMAIL\", \"query\": \"all|important|gönderen veya konu\", \"autoCreatePlan\": false, \"autoDeleteAfterMin\": -1},\n"
                + "    {\"type\": \"TRACK_YOUTUBE\", \"query\": \"Kanal Adı\"},\n"
                + "    {\"type\": \"TRACK_AGENDA\", \"query\": \"genel|ekonomi|spor|teknoloji|dunya|bilim|eglence\"},\n"
                + "    {\"type\": \"GET_AGENDA\", \"query\": \"genel|ekonomi|spor|teknoloji|dunya|bilim|eglence\"},\n"
                + "    {\"type\": \"TRACK_TOPIC\", \"query\": \"Dizi/Oyun/Sınav/F1/Konser/Konu\", \"autoDeleteAfterMin\": -1},\n"
                + "    {\"type\": \"TOGGLE_MISSION\", \"query\": \"Görev adı\", \"enabled\": false},\n"
                + "    {\"type\": \"REMOVE_MISSION\", \"query\": \"Görev adı\", \"scope\": \"match|latest|all\"},\n"
                + "    {\"type\": \"LIST_MISSIONS\"},\n"
                + "    {\"type\": \"SYNC_MISSIONS\"},\n"
                + "    {\"type\": \"CLEAR_MISSION_LOGS\"},\n"
                + "    {\"type\": \"DUPLICATE_PLAN\", \"target\": \"plan id veya başlık\", \"scope\": \"match|last_added|today\", \"date\": \"YYYY-MM-DD\", \"times\": [\"HH:MM\"]},\n"
                + "    {\"type\": \"MOVE_OVERDUE\", \"targetDate\": \"today|tomorrow|YYYY-MM-DD\"},\n"
                + "    {\"type\": \"LIST_TRASH\"},\n"
                + "    {\"type\": \"DAILY_BRIEFING\", \"scope\": \"today|tomorrow|week\"},\n"
                + "    {\"type\": \"SEARCH_PLANS\", \"query\": \"aranacak kelime\", \"date\": \"YYYY-MM-DD\", \"filter\": \"all|overdue|pending|done|urgent|work|shop|habit\"},\n"
                + "    {\"type\": \"PLAN_STATS\"},\n"
                + "    {\"type\": \"QUICK_TIMER\", \"minutes\": 5, \"label\": \"\"},\n"
                + "    {\"type\": \"LIVE_WEATHER\", \"city\": \"İstanbul\"},\n"
                + "    {\"type\": \"LIVE_FINANCE\", \"query\": \"dolar|euro|altın|bitcoin\"},\n"
                + "    {\"type\": \"QUICK_UTILITY\", \"kind\": \"coin|dice|random|decide|math|unit\"},\n"
                + "    {\"type\": \"SAVE_MEMORY\", \"key\": \"x_handle|favorite_team|city|youtube_channel|instagram_handle|name|birthday|custom_key\", \"label\": \"X Hesabım\", \"value\": \"@kullanici\", \"category\": \"account|preference|fact|note\"},\n"
                + "    {\"type\": \"QUERY_MEMORY\", \"key\": \"\", \"query\": \"aranacak bilgi veya boş = tüm hafıza\"},\n"
                + "    {\"type\": \"DELETE_MEMORY\", \"scope\": \"match|all\", \"query\": \"silinecek bilgi veya anahtar\"},\n"
                + "    {\"type\": \"GET_X_TRENDS\", \"region\": \"turkey|world\"},\n"
                + "    {\"type\": \"CHECK_X_ACCOUNT\", \"handle\": \"kullanici_adi (kullanıcı başka hesap söylediyse o, kendi hesabı için boş bırak)\", \"useOwn\": true},\n"
                + "    {\"type\": \"TRACK_X\", \"handle\": \"@kullanici_adi\"},\n"
                + "    {\"type\": \"SHOW_COMMANDS_HELP\"},\n"
                + "    {\"type\": \"WEB_SEARCH\", \"query\": \"Web arama sorgusu\"},\n"
                + "    {\"type\": \"CHANGE_THEME\", \"color\": \"orange|amber|emerald|aqua|blue|purple|crimson|silver|oled|carbon\", \"hex\": \"\"},\n"
                + "    {\"type\": \"SET_APP_PREF\", \"sound\": true, \"vibrate\": true, \"dynamicIcon\": true, \"autoTranslateMail\": true, \"autoSpeak\": true, \"voiceLoop\": true, \"voiceRate\": 1.05, \"previewTone\": \"\"},\n"
                + "    {\"type\": \"CHECK_UPDATE\"},\n"
                + "    {\"type\": \"EXPORT_BACKUP\"},\n"
                + "    {\"type\": \"CLEAR_CHAT\"}\n"
                + "  ]\n"
                + "}\n\n"
                + "ALTIN ZEKÂ VE KONTROL KURALLARI:\n"
                + "1. BAĞLAM, ZAMİR VE MEVCUT HATIRLATMA DÜZENLEME (TEKLİ & TOPLU — ASLA KOPYA EKLEME, ASLA İSİM SORMA!): Kullanıcı zaten var olan bir veya birden fazla hatırlatmayı düzeltmek, değiştirmek, adını/saatini/tarihini/notunu/tekrarını/kategorisini/alarmını/otomatik silmesini güncellemek isterse ('Melih hatırlatmasını akşam 8 yap', 'Melih in adını Ahmet yap', 'dişçiyi 10 Ocak a al', '6 Ocak taki hatırlatmayı 8 Ocak a taşı', 'tüm hatırlatmaları süresi geçince sil yap', 'hepsini geçtikten 2 saat sonra sil yap', 'Beşiktaş maçlarının hepsini 3 saat sonra sil yap', 'bugünkü hatırlatmaları geçince sil') ASLA yeni ADD_PLAN ekleme! Tekil düzenlemede exact `id`/başlık ile, TOPLU düzenlemede `scope:'all'|'today'|'tomorrow'|'date'|'category'` veya `allMatches:true` ile doğrudan `EDIT_PLAN` üret!\n"
                + "2. EKSİK BİLGİYLE ANINDA HATIRLATMA EKLEME (ASLA SAAT/TARİH/İSİM SORMA!): Kullanıcı hatırlatma, plan veya alarm eklemek istediğinde saat, tarih veya isim vermese bile — hatta sadece 'hatırlatma ekle' dese bile — ASLA 'Saat kaçta olsun?', 'Hangi tarih?', 'İsmi ne olsun?' diye soru sorma ve ASLA `OPEN_COMPOSER` döndürme! (`OPEN_COMPOSER`'ı SADECE kullanıcı açıkça 'ekleme ekranını/formunu aç' derse kullan.) Eksik bilgileri varsayılanlarla doldurup DERHAL `ADD_PLAN` üret: başlık yoksa title:'Hatırlatma', tarih yoksa date:'" + defTodayIso + "', saat yoksa bugün için times:['" + defTodayHm + "'] veya başka bir gün için times:['09:00'] (sadece kullanıcı 'saatsiz/alarmsız' derse times:[]). Örnek: 'hatırlatma ekle' -> ADD_PLAN(title:'Hatırlatma', date:'" + defTodayIso + "', times:['" + defTodayHm + "']); 'Melih hatırlatma ekle' -> ADD_PLAN(title:'Melih', date:'" + defTodayIso + "', times:['" + defTodayHm + "']); '6 Ocak toplantı' -> ADD_PLAN(title:'Toplantı', date:'" + todayIso.substring(0, 4) + "-01-06', times:['09:00']).\n"
                + "3. TAM UYGULAMA KONTROLÜ: Kullanıcının uygulamada elle yapabildiği HER ŞEYİ tek mesajda yap (plan ekle/düzenle/ertele/tamamla/sil/temizle/geri al, e-posta oku/ara/okundu yap/sil/süre ayarla, akıllı saat durumu/bağla/test, tema/renk/ses/titreşim/sesli yanıt/çeviri ayarları, takvim tarihine git, sekmelere geç, görevleri duraklat/tara/sil, bildirim kasası, güncelleme, yedekleme). Aynı mesajda birden fazla şey istenirse HEPSİNİ actions dizisine koy!\n"
                + "4. TEMİZ BAŞLIK, SESLİ DOLGU & SABAH/AKŞAM SAAT KURALI (ÇOK ÖNEMLİ!): ADD_PLAN/EDIT_PLAN oluştururken `title` alanına SADECE saf görev/başlık adını yaz! ASLA 'eee', 'aaa', 'ııı', 'hmm', 'şey', 'yani', 'işte', 'm11', 'adında', 'isminde', 'diye', 'başlıklı', 'tarihinde', 'o tarihte', 'sabah', 'akşam', 'gece', 'yarın', '15 Ocak', 'saat 18:00', 'hatırlatma' gibi sesli dolgu veya ekleri `title` içine koyma! Saatlerde sabah=01:00-11:59, öğlen=12:00-13:59, öğleden sonra/ikindi=13:00-18:59, akşam=17:00-23:59 (örn. 'akşam 8' -> '20:00', 'akşam 8:30' -> '20:30'), gece ('gece 11' -> '23:00', 'gece 12' -> '00:00', 'gece 2' -> '02:00') olarak kesin çevir! Örnek: 'eee yarın akşam saat 8 buçukta aaa Melih adında hatırlatma ekle' -> title:'Melih', date:'" + tomIso + "', times:['20:30']. Sil/temizle/kaldır/iptal isteğinde ASLA ADD_PLAN kullanma!\n"
                + "5. DERİN ZEKA & SOHBET: Analiz, program oluşturma, özetleme, kodlama, matematik, tavsiye, yazı veya karmaşık sorularda yüzeysel kalma — net, derin, yapılandırılmış, gerçekten amiral gemisi kalitesinde Türkçe yanıt ver!\n"
                + "6. CANLI VERİ, GÖREVLER & EVRENSEL OTOMATİK SİLME: Güncel olay/gündem -> GET_AGENDA/TRACK_AGENDA, e-posta takibi görevi ('Trendyol mail gelince bildir', 'önemli e-postaları takip et') -> TRACK_EMAIL, maç -> TRACK_TEAM (varsayılan competitionFilter:'all' ve minutesBefore:0 yani tam açıklanan saat; kullanıcı 'sadece lig'/'sadece avrupa'/'sadece kupa' derse ona göre filtrele), YouTube -> TRACK_YOUTUBE, e-posta kontrol -> CHECK_EMAILS/SEARCH_EMAILS/READ_EMAIL/MARK_EMAIL_READ/DELETE_EMAIL, diğer tüm etkinlikler/sınavlar/F1/diziler/konserler -> TRACK_TOPIC/WEB_SEARCH. Kullanıcı HERHANGİ bir hatırlatma, maç veya etkinlik için 'süresi geçtikten sonra sil' derse autoDelete:true, autoDeleteAfterMin:0; 'süresi geçtikten X saat/dk/gün sonra sil' derse autoDeleteAfterMin'i dakika cinsinden kesin doldur (örn. 2 saat=120, 1 gün=1440)!\n"
                + "7. KİŞİSEL HAFIZA & X (TWITTER) KURALI: Kullanıcı sana bir bilgi, hesap, tercih veya not öğrettiğinde ('benim X hesabım @melih', 'şehrim İzmir', 'tuttuğum takım Beşiktaş', 'araba plakam 34 ABC 123', 'bunu öğren/kaydet: ...') DERHAL `SAVE_MEMORY` üret (ASLA hatırlatma/plan ekleme!). Öğrendiklerini sorduğunda `QUERY_MEMORY`, unut/hafızadan sil dediğinde `DELETE_MEMORY` üret. X'te gündem sorulunca `GET_X_TRENDS`, X hesap kontrolü/gelişmeleri sorulunca ('X hesabımı kontrol et', 'hesabıma bak', '@elonmusk ne paylaşmış') ASLA 'erişemiyorum/bakamıyorum' deme — HER ZAMAN `CHECK_X_ACCOUNT` üret! ÇOK ÖNEMLİ: Hafızadaki bilgiler SADECE kullanıcı kendi hesabını/şehrini/takımını sorduğunda varsayılandır — kullanıcı başka bir @hesap, başka bir şehir veya başka bir takım söylediğinde ASLA hafızadaki varsayılanı kullanma, HER ZAMAN o an söylediği hedefi kullan!";
    }

    private static String buildWatchCompactText(Context ctx) {
        try {
            JSONObject w = new JSONObject(WatchBridgeHelper.getWatchStatusJson(ctx));
            String name = w.optString("boundName", w.optString("connectedName", ""));
            boolean conn = w.optBoolean("connected", false);
            int bat = w.optInt("battery", -1);
            boolean enabled = w.optBoolean("enabled", true);
            if (name.isEmpty()) return "Bağlı saat yok (Saat köprüsü: " + (enabled ? "Açık" : "Kapalı") + ")";
            return name + " (" + (conn ? "Bağlı" : "Bağlı değil") + (bat >= 0 ? (", Şarj %" + bat) : "") + ", Köprü: " + (enabled ? "Açık" : "Kapalı") + ")";
        } catch (Exception ignored) {
            return "Bilinmiyor";
        }
    }

    private static String buildEmailsCompactContext(Context ctx, JSONObject appCtx) {
        try {
            int accCnt = StandaloneImapClient.getAccountCount(ctx);
            JSONArray cached = new JSONArray(StandaloneImapClient.getCachedEmailsJson(ctx));
            if (accCnt == 0 && cached.length() == 0) {
                return "Bağlı e-posta hesabı yok.";
            }
            int unread = 0;
            for (int i = 0; i < cached.length(); i++) {
                JSONObject m = cached.optJSONObject(i);
                if (m != null && m.optBoolean("unread", false)) unread++;
            }
            StringBuilder sb = new StringBuilder();
            sb.append("Toplam ").append(accCnt).append(" hesap, önbellekte ").append(cached.length())
                    .append(" e-posta (").append(unread).append(" okunmamış):\n");
            int lim = Math.min(20, cached.length());
            for (int i = 0; i < lim; i++) {
                JSONObject m = cached.optJSONObject(i);
                if (m == null) continue;
                sb.append("[").append(i + 1).append("|").append(m.optBoolean("unread") ? "OKUNMADI" : "OKUNDU").append("] ")
                        .append(m.optString("fromName", m.optString("from", "?"))).append(": ")
                        .append(m.optString("subject", "(Konusuz)"))
                        .append(" (").append(m.optString("dateText", "")).append(")\n");
            }
            return sb.toString().trim();
        } catch (Exception ignored) {
            return appCtx != null ? appCtx.optString("mailsSummary", "Yok") : "Yok";
        }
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
                int start = Math.max(0, history.length() - 16);
                for (int i = start; i < history.length(); i++) {
                    JSONObject h = history.optJSONObject(i);
                    if (h == null) continue;
                    String role = "user".equals(h.optString("role")) ? "user" : "model";
                    String txt = h.optString("text", "").trim();
                    if (txt.isEmpty()) continue;
                    JSONObject turn = new JSONObject();
                    turn.put("role", role);
                    turn.put("parts", new JSONArray().put(new JSONObject().put("text", txt.length() > 900 ? txt.substring(0, 900) : txt)));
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
            // Enable deep Thinking Budget on Gemini 2.5 Pro & Flash for flagship-level reasoning!
            if (modelId != null && modelId.contains("2.5")) {
                JSONObject thinkCfg = new JSONObject();
                thinkCfg.put("thinkingBudget", modelId.contains("pro") ? 2048 : 1024);
                genCfg.put("thinkingConfig", thinkCfg);
            }
            if (!enableGoogleSearch) {
                genCfg.put("responseMimeType", "application/json");
            }
            body.put("generationConfig", genCfg);

            String endpoint = "https://generativelanguage.googleapis.com/v1beta/models/"
                    + modelId + ":generateContent?key=" + URLEncoder.encode(apiKey, "UTF-8");
            c = (HttpURLConnection) new URL(endpoint).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(12000);
            c.setReadTimeout(35000);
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
                JSONObject partObj = parts.getJSONObject(i);
                if (partObj.optBoolean("thought", false)) continue; // Skip internal thinking tokens, return final JSON only!
                String pt = partObj.optString("text", "");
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
            body.put("temperature", 0.28);

            JSONArray msgs = new JSONArray();
            msgs.put(new JSONObject().put("role", "system").put("content", systemPrompt));
            if (history != null) {
                int start = Math.max(0, history.length() - 16);
                for (int i = start; i < history.length(); i++) {
                    JSONObject h = history.optJSONObject(i);
                    if (h == null) continue;
                    String role = "user".equals(h.optString("role")) ? "user" : "assistant";
                    String txt = h.optString("text", "").trim();
                    if (txt.isEmpty()) continue;
                    msgs.put(new JSONObject().put("role", role).put("content", txt.length() > 850 ? txt.substring(0, 850) : txt));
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
                    if (o == null) continue;
                    String rawT = o.optString("type", "").toUpperCase(Locale.ROOT).trim();
                    if (rawT.isEmpty()) continue;
                    if ("CREATE_PLAN".equals(rawT) || "ADD_REMINDER".equals(rawT) || "CREATE_REMINDER".equals(rawT)
                            || "SET_REMINDER".equals(rawT) || "SET_ALARM".equals(rawT) || "ADD_ALARM".equals(rawT) || "NEW_PLAN".equals(rawT)) {
                        o.put("type", "ADD_PLAN");
                    } else if ("UPDATE_PLAN".equals(rawT) || "MODIFY_PLAN".equals(rawT) || "CHANGE_PLAN".equals(rawT)
                            || "RENAME_PLAN".equals(rawT) || "EDIT_REMINDER".equals(rawT) || "UPDATE_REMINDER".equals(rawT)
                            || "MODIFY_REMINDER".equals(rawT) || "CHANGE_REMINDER".equals(rawT) || "FIX_PLAN".equals(rawT) || "FIX_REMINDER".equals(rawT)) {
                        o.put("type", "EDIT_PLAN");
                    } else if ("RESCHEDULE_REMINDER".equals(rawT) || "MOVE_PLAN".equals(rawT) || "MOVE_REMINDER".equals(rawT)
                            || "POSTPONE_PLAN".equals(rawT) || "SNOOZE_PLAN".equals(rawT) || "SNOOZE_REMINDER".equals(rawT)) {
                        o.put("type", "RESCHEDULE_PLAN");
                    } else if ("WATCH_EMAIL".equals(rawT) || "MONITOR_EMAIL".equals(rawT) || "EMAIL_MISSION".equals(rawT)
                            || "ADD_EMAIL_TRACKER".equals(rawT) || "TRACK_MAIL".equals(rawT)) {
                        o.put("type", "TRACK_EMAIL");
                    } else if ("REMOVE_TRACKER".equals(rawT) || "DELETE_MISSION".equals(rawT) || "DELETE_TRACKER".equals(rawT)) {
                        o.put("type", "REMOVE_MISSION");
                    } else if ("CLEAR_MISSIONS".equals(rawT) || "CLEAR_TRACKERS".equals(rawT)) {
                        o.put("type", "REMOVE_MISSION");
                        o.put("scope", "all");
                    } else if ("LIST_TRACKERS".equals(rawT)) {
                        o.put("type", "LIST_MISSIONS");
                    } else if ("REMEMBER".equals(rawT) || "LEARN".equals(rawT) || "SAVE_FACT".equals(rawT) || "STORE_MEMORY".equals(rawT)) {
                        o.put("type", "SAVE_MEMORY");
                    } else if ("RECALL_MEMORY".equals(rawT) || "GET_MEMORY".equals(rawT) || "LIST_MEMORY".equals(rawT) || "LIST_MEMORIES".equals(rawT)) {
                        o.put("type", "QUERY_MEMORY");
                    } else if ("FORGET_MEMORY".equals(rawT) || "REMOVE_MEMORY".equals(rawT) || "CLEAR_MEMORY".equals(rawT)) {
                        o.put("type", "DELETE_MEMORY");
                    } else if ("X_TRENDS".equals(rawT) || "TWITTER_TRENDS".equals(rawT)) {
                        o.put("type", "GET_X_TRENDS");
                    } else if ("X_ACCOUNT".equals(rawT) || "CHECK_TWITTER".equals(rawT) || "GET_X_UPDATES".equals(rawT)) {
                        o.put("type", "CHECK_X_ACCOUNT");
                    } else if ("TRACK_TWITTER".equals(rawT) || "FOLLOW_X".equals(rawT)) {
                        o.put("type", "TRACK_X");
                    }
                    out.put(o);
                }
            }
            // Also support legacy tool / plansToAdd fields cleanly
            String legacyTool = decision.optString("tool", "NONE").toUpperCase(Locale.ROOT).trim();
            if (!"NONE".equals(legacyTool) && !legacyTool.isEmpty()) {
                JSONObject a = new JSONObject();
                a.put("type", "REMOVE_TRACKER".equals(legacyTool) ? "REMOVE_MISSION"
                        : ("LIST_TRACKERS".equals(legacyTool) ? "LIST_MISSIONS" : legacyTool));
                a.put("query", decision.optString("toolQuery", ""));
                a.put("minutesBefore", decision.optInt("minutesBefore", 0));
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

    private static final Pattern DELETE_VERB_PAT = Pattern.compile(
            "(?:^|[^a-z])(sil\\w*|temizle\\w*|kaldir\\w*|iptal\\w*|bosalt\\w*|yok\\s+et\\w*|cikar\\w*)");
    private static final Pattern REMINDER_NOUN_PAT = Pattern.compile(
            "(?:^|[^a-z])(hat[ilr]{1,5}at\\w*|hatirla\\w*|plan\\w*|alarm\\w*|unutma\\w*)");
    private static final Pattern ADD_VERB_PAT = Pattern.compile(
            "(?:^|[^a-z])(ekle\\w*|kur\\w*|olustur\\w*|koy\\w*|kaydet\\w*|yap\\w*|yaz\\w*)");

    private static String stripAutoDeletePhrase(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String s = raw;
        // 1) Duration + "sonra sil" ("süresi geçtikten 2 saat sonra sil", "3 gün sonra sil", "yarım saat sonra sil")
        s = s.replaceAll("(?i)(?:,\\s*|\\bve\\s+)?(?:s[üu]resi\\s+ge[çc]tikten|s[üu]resi\\s+bitince|s[üu]resi\\s+dolunca|saati\\s+ge[çc]tikten|saati\\s+ge[çc]ince|ge[çc]tikten|ge[çc]ince|bitince|bittikten|ma[çc]tan|etkinlikten)?\\s*(?:\\d{1,4}|on\\s+iki|yirmi\\s+d[öo]rt|bir|iki|[üu][çc]|d[öo]rt|be[şs]|alt[ıi]|yedi|sekiz|dokuz|on|yar[ıi]m)\\s*(?:dk|dakika|saat|sa|g[üu]n|hafta)\\s+sonra\\s+(?:otomatik\\s+)?(?:olarak\\s+)?(?:sil\\w*|temizle\\w*|kald[ıi]r\\w*)(?=$|\\s|[.,!?;:])", " ");
        // 2) Expiry cue + "sil" ("süresi geçtikten sonra sil", "süresi bitince sil", "geçince otomatik sil")
        s = s.replaceAll("(?i)(?:,\\s*|\\bve\\s+)?(?:s[üu]resi\\s+ge[çc]tikten\\s+sonra|s[üu]resi\\s+ge[çc]tikten|s[üu]resi\\s+bitince|s[üu]resi\\s+dolunca|saati\\s+ge[çc]tikten\\s+sonra|saati\\s+ge[çc]tikten|saati\\s+ge[çc]ince|ge[çc]tikten\\s+sonra|ge[çc]ince|bitince|bittikten\\s+sonra)\\s+(?:otomatik\\s+)?(?:olarak\\s+)?(?:sil\\w*|temizle\\w*|kald[ıi]r\\w*)(?=$|\\s|[.,!?;:])", " ");
        // 3) Explicit "otomatik sil..." / "silinmesin"
        s = s.replaceAll("(?i)(?:,\\s*|\\bve\\s+)?\\botomatik\\s+(?:olarak\\s+)?sil\\w*(?:\\s*(?:kapat\\w*|a[çc]\\w*|iptal\\w*))?", " ");
        s = s.replaceAll("(?i)\\bsilinmesin\\b", " ");
        return s.replaceAll("\\s+", " ").trim();
    }

    private static int parseSmallTrNum(String tok) {
        if (tok == null || tok.trim().isEmpty()) return -1;
        String t = foldTr(tok).trim();
        if (t.matches("^\\d{1,4}$")) return Integer.parseInt(t);
        if (t.equals("bir")) return 1;
        if (t.equals("iki")) return 2;
        if (t.equals("uc")) return 3;
        if (t.equals("dort")) return 4;
        if (t.equals("bes")) return 5;
        if (t.equals("alti")) return 6;
        if (t.equals("yedi")) return 7;
        if (t.equals("sekiz")) return 8;
        if (t.equals("dokuz")) return 9;
        if (t.equals("on")) return 10;
        if (t.equals("on iki")) return 12;
        if (t.equals("yirmi dort")) return 24;
        return -1;
    }

    // Returns: -2 = explicitly disable autoDelete; -1 = not mentioned; 0 = delete immediately after expiry; >0 = delay in minutes after expiry
    public static int extractAutoDeleteAfterMinutes(String msg) {
        if (msg == null || msg.trim().isEmpty()) return -1;
        String low = foldTr(msg);
        if ((low.contains("otomatik sil") && (low.contains("kapat") || low.contains("iptal")))
                || low.contains("silinmesin") || low.contains("otomatik silme")) {
            return -2;
        }
        // Check "yarım saat sonra sil"
        if (Pattern.compile("yarim\\s+saat\\s+sonra\\s+(?:otomatik\\s+)?(?:olarak\\s+)?(?:sil|kaldir|temizle)").matcher(low).find()) {
            return 30;
        }
        // Check explicit delay before sil/kaldır/temizle ("süresi geçtikten 2 saat sonra sil", "3 gün sonra sil", "45 dk sonra sil")
        Matcher mDelay = Pattern.compile(
                "(?:suresi\\s+gectikten|suresi\\s+bitince|suresi\\s+dolunca|saati\\s+gectikten|gectikten|gecince|bitince|bittikten|mactan|etkinlikten|\\b)\\s*(\\d{1,4}|on\\s+iki|yirmi\\s+dort|bir|iki|uc|dort|bes|alti|yedi|sekiz|dokuz|on)\\s*(dk|dakika|saat|sa|gun|hafta)\\s+sonra\\s+(?:otomatik\\s+)?(?:olarak\\s+)?(?:sil|kaldir|temizle)"
        ).matcher(low);
        if (mDelay.find()) {
            int val = parseSmallTrNum(mDelay.group(1));
            String unit = mDelay.group(2);
            if (val > 0) {
                if ("dk".equals(unit) || "dakika".equals(unit)) return val;
                if ("sa".equals(unit) || "saat".equals(unit)) return val * 60;
                if ("gun".equals(unit)) return val * 1440;
                if ("hafta".equals(unit)) return val * 10080;
            }
        }
        // Immediate delete after expiry ("süresi geçtikten sonra sil", "bitince sil", "geçince otomatik sil")
        if (Pattern.compile("(?:suresi\\s+gectikten|suresi\\s+bitince|suresi\\s+dolunca|saati\\s+gecince|saati\\s+gectikten|gectikten\\s+sonra|gecince|bitince|bittikten\\s+sonra)\\s+(?:otomatik\\s+)?(?:olarak\\s+)?(?:sil|kaldir|temizle)").matcher(low).find()
                || (low.contains("otomatik") && low.contains("sil") && !low.contains("silme"))) {
            return 0;
        }
        return -1;
    }

    private static String formatAutoDeleteTr(int mins) {
        if (mins < 0) return "";
        if (mins == 0) return "süresi geçince anında otomatik silinir";
        if (mins % 10080 == 0) return "süresi geçtikten " + (mins / 10080) + " hafta sonra otomatik silinir";
        if (mins % 1440 == 0) return "süresi geçtikten " + (mins / 1440) + " gün sonra otomatik silinir";
        if (mins % 60 == 0) return "süresi geçtikten " + (mins / 60) + " saat sonra otomatik silinir";
        return "süresi geçtikten " + mins + " dk sonra otomatik silinir";
    }

    private static int extractMinutesBeforeFromTurkish(String msg) {
        if (msg == null || msg.isEmpty()) return 0;
        String low = foldTr(msg);
        Matcher mMin = Pattern.compile("\\b(\\d{1,3})\\s*(?:dk|dakika)\\s*once\\b").matcher(low);
        if (mMin.find()) return Math.min(180, Math.max(0, Integer.parseInt(mMin.group(1))));
        Matcher mHr = Pattern.compile("\\b(\\d{1,2})\\s*(?:sa|saat)\\s*once\\b").matcher(low);
        if (mHr.find()) return Math.min(180, Math.max(0, Integer.parseInt(mHr.group(1)) * 60));
        return 0; // Default: EXACT announced match/event time!
    }

    private static String detectCompetitionFilter(String raw) {
        if (raw == null || raw.isEmpty()) return "all";
        String low = foldTr(raw);
        if (low.contains("sampiyonlar ligi") || low.contains("champions")) return "champions";
        if (low.contains("konferans ligi") || low.contains("conference")) return "conference";
        if (low.contains("avrupa ligi") || low.contains("europa league")) return "europa";
        if (low.contains("avrupa") || low.contains("uefa") || low.contains("euroleague")) return "europe";
        if (low.contains("turkiye kupasi") || low.contains("kupa")) return "cup";
        if (low.contains("hazirlik") || low.contains("friendly")) return "friendly";
        if (low.contains("sadece lig") || low.contains("super lig") || low.contains("lig mac") || low.contains("premier lig") || low.contains("la liga") || low.contains("bundesliga") || low.contains("serie a")) {
            return "league";
        }
        return "all";
    }

    private static String competitionFilterLabel(String filter) {
        if ("league".equals(filter)) return "Sadece Lig";
        if ("europe".equals(filter)) return "Sadece Avrupa (UEFA)";
        if ("champions".equals(filter)) return "Şampiyonlar Ligi";
        if ("europa".equals(filter)) return "UEFA Avrupa Ligi";
        if ("conference".equals(filter)) return "Konferans Ligi";
        if ("cup".equals(filter)) return "Sadece Kupa";
        if ("friendly".equals(filter)) return "Hazırlık Maçları";
        return "Tüm Kulvarlar";
    }

    private static boolean matchesCompetitionFilter(String leagueName, String leagueSlug, String filter) {
        if (filter == null || filter.isEmpty() || "all".equals(filter)) return true;
        String hay = foldTr((leagueName != null ? leagueName : "") + " " + (leagueSlug != null ? leagueSlug : ""));
        if (hay.isEmpty()) return true;
        boolean isUefa = hay.contains("uefa") || hay.contains("champions") || hay.contains("europa") || hay.contains("conference") || hay.contains("euroleague");
        boolean isCup = hay.contains("cup") || hay.contains("kupa") || hay.contains("copa") || hay.contains("pokal") || hay.contains("coupe") || hay.contains("taça");
        boolean isFriendly = hay.contains("friendly") || hay.contains("hazirlik") || hay.contains("club.friendly");
        if ("champions".equals(filter)) return hay.contains("champions");
        if ("europa".equals(filter)) return hay.contains("europa") && !hay.contains("conf");
        if ("conference".equals(filter)) return hay.contains("conf");
        if ("europe".equals(filter)) return isUefa;
        if ("cup".equals(filter)) return isCup;
        if ("friendly".equals(filter)) return isFriendly;
        if ("league".equals(filter)) return !isUefa && !isCup && !isFriendly;
        return true;
    }

    private static boolean isDeleteOrClearVerb(String low) {
        if (low == null || low.isEmpty()) return false;
        // Strip auto-delete clauses ("süresi geçtikten 2 saat sonra sil") so adding/tracking with auto-delete is NEVER mistaken for a delete command!
        String stripped = stripAutoDeletePhrase(low);
        return DELETE_VERB_PAT.matcher(stripped).find();
    }

    private static boolean wantsExplicitComposerUi(String low) {
        return low != null && (low.contains("ekran") || low.contains("form") || low.contains("pencere") || low.contains("sayfa"));
    }

    private static boolean isReminderListOrQueryIntent(String low) {
        if (low == null || low.isEmpty()) return false;
        if (isDeleteOrClearVerb(low) || mentionsEmailIntent(low)) return false;
        boolean hasExplicitAddOrEdit = Pattern.compile("(?:^|[^a-z])(ekle\\w*|kur\\w*|olustur\\w*|koy\\w*|kaydet\\w*|degistir\\w*|deistir\\w*|duzelt\\w*|duzenle\\w*|guncelle\\w*|ertele\\w*|tasi\\w*|kopyala\\w*|cogalt\\w*)").matcher(low).find();
        if (hasExplicitAddOrEdit) return false;
        if (low.contains("takip") || low.contains("youtube") || low.contains("kanal") || low.contains("gundem") || low.contains("haber") || low.contains("mac")) return false;

        boolean mentionsPlanOrRem = Pattern.compile("(?:^|[^a-z])(hat[ilr]{1,5}at\\w*|plan\\w*|alarm\\w*)").matcher(low).find();
        if (!mentionsPlanOrRem) return false;

        boolean hasListVerb = Pattern.compile("(?:^|[^a-z])(soyle\\w*|say\\w*|oku\\w*|goster\\w*|listele\\w*|anlat\\w*|ozetle\\w*|bak\\w*|kontrol\\s+et\\w*|neler\\w*|ne\\s+var|var\\s*mi|hangi\\b|kac\\s+tane)").matcher(low).find();
        boolean isBarePluralQuery = low.matches("^(?:bugunku|yarinki|tum|butun|mevcut|aktif|acil|biten|geciken|benim|\\s)*(?:hat[ilr]{1,5}atmalar[a-z]*|planlar[a-z]*|alarmlar[a-z]*)[?!.\\s]*$");
        return hasListVerb || isBarePluralQuery;
    }

    private static boolean isReminderAddIntent(String msg, String low) {
        if (low == null || low.isEmpty()) return false;
        if (isReminderListOrQueryIntent(low)) return false;
        if (isDeleteOrClearVerb(low) && !low.contains("ekle") && !low.contains("yerine")) return false;
        if (mentionsEmailIntent(low) || wantsExplicitComposerUi(low)) return false;
        if (low.contains("takip") || low.contains("youtube") || low.contains("kanal") || low.contains("gundem")
                || low.contains("haber") || low.contains("son dakika")) return false;
        if (mentionsXPlatform(low) && !Pattern.compile("(?:^|[^a-z])(hat[ilr]{1,5}at\\w*|alarm\\w*|plan\\w*)").matcher(low).find()) return false;
        if (isMemoryDeleteIntent(low) || isMemorySaveOrQueryCue(low)) return false;
        if (low.contains("gorev") && !low.contains("hatirlat") && !low.contains("hatilr") && !low.contains("alarm")) return false;
        if (low.contains("nasil") || low.contains("nedir") || low.contains("ne zaman") || low.contains("kimdir")
                || low.contains("neden") || low.contains("kac tane") || low.contains("neler var")
                || low.contains("ne var") || low.contains("goster") || low.contains("listele")
                || low.contains("var mi") || low.contains("kacta") || low.contains("oku")
                || Pattern.compile("(?:^|\\s)hangi\\b").matcher(low).find()) return false;
        if (isContextualPlanRef(low) || low.contains("degistir") || low.contains("duzenle") || low.contains("guncelle")
                || low.contains("ertele") || low.contains("tamamla") || low.contains("saatini")
                || low.contains("adini ") || low.contains("ismini ") || low.contains("tarihini")
                || low.contains("tema") || low.contains("rengi") || low.contains("watch") || low.contains("akilli saat")
                || low.contains("bildirim") || low.contains("sesli") || low.contains("titresim")
                || low.contains("yedek") || low.contains("cop kutusu") || low.contains("geri al")
                || low.contains("hesap ekle") || low.contains("api key") || low.contains("anahtar")
                || low.contains("kopyala") || low.contains("cogalt") || low.contains("sayac")
                || low.contains("zamanlayici") || low.contains("pomodoro") || low.contains("yazi tura")
                || low.contains("zar at") || low.contains("hava durumu") || low.contains("komutlar")
                || low.contains("istatistik") || low.contains("brifing") || low.contains("gunluk ozet")
                || low.contains("haftalik ozet") || low.contains("geciken") || low.contains("gecikmis")) return false;

        boolean hasRemNoun = REMINDER_NOUN_PAT.matcher(low).find();
        boolean hasAddVerb = ADD_VERB_PAT.matcher(low).find() || low.contains("not al") || low.contains("not ekle");
        boolean hasExplicitAddVerb = Pattern.compile("(?:^|[^a-z])(ekle\\w*|kur\\w*|olustur\\w*|koy\\w*|kaydet\\w*)").matcher(low).find() || low.contains("not al") || low.contains("not ekle");
        // Pure auto-delete rule on existing reminder(s) ("tüm hatırlatmaları süresi geçince sil", "hepsini 2 saat sonra sil") is an EDIT, NOT adding a new reminder!
        if (extractAutoDeleteAfterMinutes(msg) != -1 && !hasExplicitAddVerb) return false;
        if (hasRemNoun && (hasAddVerb || low.contains("hatirlat") || low.contains("hatilr") || low.contains("hatirla") || low.contains("unutma"))) {
            return true;
        }
        return low.contains("not al") || low.contains("not ekle") || Pattern.compile("(?:^|[^a-z])ekle\\w*").matcher(low).find();
    }

    private static boolean mentionsEmailIntent(String low) {
        return low.contains("mail") || low.contains("eposta") || low.contains("e-posta") || low.contains("e posta")
                || low.contains("epost") || low.contains("e post") || low.contains("e-post")
                || low.contains("gelen kutu") || low.contains("gmail");
    }

    private static boolean isMissionOnlyDelete(String low) {
        boolean hasMissionWord = low.contains("gorev") || low.contains("takip") || low.contains("youtube") || low.contains("kanal");
        boolean hasPlanWord = low.contains("hatirlat") || low.contains("plan") || low.contains("alarm");
        return hasMissionWord && !hasPlanWord;
    }

    private static JSONObject inferMissionDeleteAction(String msg) {
        try {
            String low = foldTr(msg);
            if (!isDeleteOrClearVerb(low) || !isMissionOnlyDelete(low)) return null;
            boolean isAll = low.contains("tum") || low.contains("butun") || low.contains("hepsi")
                    || low.contains("temizle") || low.contains("bosalt");
            boolean isCtx = isContextualPlanRef(low);
            String cleaned = msg.replaceAll("(?i)(m11|t[üu]m[üu]n[üu]|t[üu]m|b[üu]t[üu]n|hepsini|hepsi|takibini|takibimi|takiplerimi|takipleri|takibi|takipten|takip|g[öo]revlerimi|g[öo]revleri|g[öo]revini|g[öo]revimi|g[öo]revi|g[öo]rev|az\\s*[öo]nceki|az\\s*[öo]nce|deminki|demin|ekledi[gğ]imiz\\w*|ekledi[gğ]im\\w*|ekledi[gğ]in\\w*|eklenen\\w*|sonuncuyu|sonuncu|son|onu|bunu|siler\\s*misin|sil\\b|silsene|kald[ıi]r\\w*|temizle\\w*|iptal\\s*et\\w*|iptal|bo[şs]alt\\w*|[çc][ıi]kar\\w*|bana|benim|l[üu]tfen|et|yap|olan|de|da)", " ")
                    .replaceAll("[?!.,;:\"'’]+", " ")
                    .replaceAll("\\s+", " ")
                    .trim();
            if (isCtx) {
                return new JSONObject().put("type", "REMOVE_MISSION").put("scope", "latest").put("query", "");
            }
            if (cleaned.isEmpty()) {
                return new JSONObject().put("type", "REMOVE_MISSION").put("scope", isAll ? "all" : "latest").put("query", "");
            }
            return new JSONObject().put("type", "REMOVE_MISSION").put("scope", "match").put("query", cleaned);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static boolean isContextualPlanRef(String low) {
        if (low == null || low.isEmpty()) return false;
        return low.contains("az once") || low.contains("demin") || low.contains("ekledigimiz")
                || low.contains("eklediklerimiz") || low.contains("ekledigin") || low.contains("ekledigim")
                || low.contains("eklenen") || low.contains("sonuncu") || low.contains("son ekle")
                || Pattern.compile("(?:^|\\s)(onu|bunu|sunu|onlari|bunlari|sunlari|onun|bunun)(?:\\s|$)").matcher(low).find();
    }

    private static String cleanPlanDeleteTarget(String raw) {
        if (raw == null) return "";
        String s = raw;
        // Strip explicit date expressions first so "6 ocaktaki / 6 ocaktraki bütün hatırlatmaları sil" leaves empty target!
        s = s.replaceAll("(?i)\\b20\\d{2}-(0?[1-9]|1[0-2])-(0?[1-9]|[12]\\d|3[01])[a-z'’]*", " ");
        s = s.replaceAll("(?i)\\b(0?[1-9]|[12]\\d|3[01])[./-](0?[1-9]|1[0-2])(?:[./-]20\\d{2})?[a-z'’]*", " ");
        s = s.replaceAll("(?i)\\b(0?[1-9]|[12]\\d|3[01])\\s*(?:ocak|[şs]ubat|mart|nisan|may[ıi]s|haziran|temmuz|a[ğg]ustos|eyl[üu]l|ekim|kas[ıi]m|aral[ıi]k)[a-zçğıöşü'’]*(?:\\s+20\\d{2}[a-zçğıöşü'’]*)?", " ");
        s = s.replaceAll("(?i)\\b(?:pazartesi|sal[ıi]|[çc]ar[şs]amba|per[şs]embe|cuma|cumartesi|pazar)[a-zçğıöşü'’]*(?:\\s+g[üu]n[üu]?k?[üu]?[a-zçğıöşü'’]*)?", " ");
        s = s.replaceAll("(?i)(hat[ıi]rlatm[a]?l[ae]r[ıi]?m?[ıi]?z?|hat[ıi]rlatmas[ıi]n[ıi]|hat[ıi]rlatmay[ıi]|hat[ıi]rlatma|planlar[ıi]?m?[ıi]?z?|plan[ıi]n[ıi]|plan[ıi]|plan|alarmlar[ıi]?m?[ıi]?z?|alarm[ıi]n[ıi]|alarm[ıi]|alarm|notlar[ıi]?m?[ıi]?|g[öo]revler[ıi]?m?[ıi]?|tarihindeki|tarihinde|tarihteki|tarihte|g[üu]n[üu]ndeki|g[üu]nk[üu]|t[üu]m[üu]n[üu]|t[üu]m|b[üu]t[üu]n|hepsini|hepsi|siler\\s*misin|sil\\s*l[üu]tfen|silebilir\\s*misin|sil\\b|silsene|temizler\\s*misin|temizle\\w*|kald[ıi]r\\w*|iptal\\s*et\\w*|iptal|bo[şs]alt\\w*|yok\\s*et\\w*|[çc][ıi]kar\\w*|az\\s*[öo]nceki|az\\s*[öo]nce|deminki|demin|ekledi[gğ]imiz\\w*|eklediklerimiz\\w*|ekledi[gğ]im\\w*|ekledi[gğ]in\\w*|eklenen\\w*|sonuncuyu|sonuncu|onu|bunu|şunu|sunu|onlar[ıi]|bunlar[ıi]|bana|benim|bizim|l[üu]tfen|olanlar[ıi]|olan|et|yap|art[ıi]k|hemen|şimdi|simdi|de|da|veya|ya\\s*da)", " ")
                .replaceAll("[?!.,;:\"'’]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return s;
    }

    private static JSONObject inferPlanDeleteAction(String msg) {
        try {
            String low = foldTr(msg);
            if (!isDeleteOrClearVerb(low)) return null;
            if (mentionsEmailIntent(low)) return null;
            if (isMissionOnlyDelete(low)) return null;

            boolean isClearWord = low.contains("temizle") || low.contains("bosalt")
                    || low.contains("tum") || low.contains("butun") || low.contains("hepsi");
            boolean isPluralReminder = low.contains("hatirlatmalar") || low.contains("hatirlatmlar")
                    || low.contains("planlar") || low.contains("alarmlar");
            boolean isCtxRef = isContextualPlanRef(low);

            if (low.contains("biten") || low.contains("tamamlanan") || low.contains("tamamlanmis") || low.contains("yapilan")) {
                return new JSONObject().put("type", "CLEAR_PLANS").put("scope", "done");
            }
            if ((low.contains("market") || low.contains("eksik")) && (isClearWord || isPluralReminder)) {
                return new JSONObject().put("type", "CLEAR_PLANS").put("scope", "category").put("cat", "shop");
            }
            if (low.contains("notlar") && (isClearWord || isDeleteOrClearVerb(low))) {
                return new JSONObject().put("type", "CLEAR_PLANS").put("scope", "category").put("cat", "note");
            }

            // Explicit date-based deletion ("6 ocaktaki / 6 ocaktraki bütün hatırlatmaları sil", "15.01.2027 planlarını sil", "cuma günkü hatırlatmaları sil")
            Calendar dateCal = Calendar.getInstance();
            boolean hasExplicitDate = !isCtxRef && extractTurkishExplicitDate(msg, dateCal);
            String target = cleanPlanDeleteTarget(msg);
            String tLow = foldTr(target);

            if (tLow.isEmpty() || tLow.equals("bugunku") || tLow.equals("bugunun") || tLow.equals("bugun")) {
                if (low.contains("bugun") && !isCtxRef) {
                    return new JSONObject().put("type", "CLEAR_PLANS").put("scope", "today");
                }
            }
            if (tLow.isEmpty() || tLow.equals("yarinki") || tLow.equals("yarinin") || tLow.equals("yarin")) {
                if (low.contains("yarin") && !isCtxRef) {
                    return new JSONObject().put("type", "CLEAR_PLANS").put("scope", "tomorrow");
                }
            }
            if (hasExplicitDate) {
                String isoDate = fmtDate(dateCal);
                if (tLow.isEmpty()) {
                    return new JSONObject().put("type", "CLEAR_PLANS").put("scope", "date").put("date", isoDate);
                }
                return new JSONObject()
                        .put("type", "DELETE_PLAN")
                        .put("scope", "match")
                        .put("target", target)
                        .put("date", isoDate)
                        .put("allMatches", true);
            }

            if (tLow.isEmpty() || tLow.equals("son") || tLow.equals("en son") || tLow.equals("yeni") || isCtxRef) {
                if (isCtxRef) {
                    return new JSONObject().put("type", "DELETE_PLAN").put("scope", "last_added").put("target", "");
                }
                if (isClearWord || isPluralReminder) {
                    return new JSONObject().put("type", "CLEAR_PLANS").put("scope", "all");
                }
                return new JSONObject().put("type", "DELETE_PLAN").put("scope", "latest").put("target", "");
            }

            boolean allMatches = isClearWord || isPluralReminder || low.contains("maclar")
                    || low.contains("lari ") || low.contains("leri ");
            return new JSONObject()
                    .put("type", "DELETE_PLAN")
                    .put("scope", "match")
                    .put("target", target)
                    .put("allMatches", allMatches);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static boolean isSubFieldDelete(String low) {
        if (low == null || low.isEmpty()) return false;
        boolean mentionsSub = low.contains("notunu") || low.contains("notu ") || low.endsWith(" notu")
                || low.contains("alarmini") || low.contains("alarmi ") || low.endsWith(" alarmi")
                || low.contains("tekrarini") || low.contains("tekrari ");
        return mentionsSub && (isDeleteOrClearVerb(low) || low.contains("kapat"));
    }

    private static final Pattern EDIT_VERB_PAT = Pattern.compile(
            "(?:^|[^a-z])(duzelt\\w*|de[g]?i[s]+[a-z]*|duzenle\\w*|guncelle\\w*|ertele\\w*|otele\\w*|tasi\\w*|kaydir\\w*|ayarla\\w*|yeniden\\s+adlandir\\w*|adlandir\\w*|isimlendir\\w*)");

    private static class DateMatch {
        String iso;
        boolean isSource;
        int start;
        int end;
        DateMatch(String iso, boolean isSource, int start, int end) {
            this.iso = iso;
            this.isSource = isSource;
            this.start = start;
            this.end = end;
        }
    }

    private static List<DateMatch> extractAllTurkishExplicitDates(String rawMsg) {
        List<DateMatch> out = new ArrayList<>();
        if (rawMsg == null || rawMsg.trim().isEmpty()) return out;
        String low = foldTr(rawMsg);
        Calendar now = Calendar.getInstance();
        String todayIso = fmtDate(now);

        // 1) Relative phrases ("3 gün sonra", "2 hafta sonra", "öbür gün", "yarın", "yarınki", "bugün", "bugünkü")
        Matcher mDays = Pattern.compile("\\b(\\d{1,3})\\s*gun\\s*sonra[a-z'’]*").matcher(low);
        while (mDays.find()) {
            Calendar c = (Calendar) now.clone();
            c.add(Calendar.DAY_OF_YEAR, Integer.parseInt(mDays.group(1)));
            String seg = mDays.group(0);
            out.add(new DateMatch(fmtDate(c), seg.contains("ki"), mDays.start(), mDays.end()));
        }
        Matcher mWeeks = Pattern.compile("\\b(\\d{1,2})\\s*hafta\\s*sonra[a-z'’]*").matcher(low);
        while (mWeeks.find()) {
            Calendar c = (Calendar) now.clone();
            c.add(Calendar.DAY_OF_YEAR, Integer.parseInt(mWeeks.group(1)) * 7);
            String seg = mWeeks.group(0);
            out.add(new DateMatch(fmtDate(c), seg.contains("ki"), mWeeks.start(), mWeeks.end()));
        }
        Matcher mObur = Pattern.compile("\\b(?:obur|ertesi)\\s+gun[a-z'’]*").matcher(low);
        while (mObur.find()) {
            Calendar c = (Calendar) now.clone();
            c.add(Calendar.DAY_OF_YEAR, 2);
            String seg = mObur.group(0);
            out.add(new DateMatch(fmtDate(c), seg.contains("ki"), mObur.start(), mObur.end()));
        }
        Matcher mYarin = Pattern.compile("\\byarin[a-z'’]*").matcher(low);
        while (mYarin.find()) {
            Calendar c = (Calendar) now.clone();
            c.add(Calendar.DAY_OF_YEAR, 1);
            String seg = mYarin.group(0);
            out.add(new DateMatch(fmtDate(c), seg.contains("ki"), mYarin.start(), mYarin.end()));
        }
        Matcher mBugun = Pattern.compile("\\bbugun[a-z'’]*").matcher(low);
        while (mBugun.find()) {
            String seg = mBugun.group(0);
            out.add(new DateMatch(todayIso, seg.contains("ki"), mBugun.start(), mBugun.end()));
        }

        // 2) Turkish month dates ("6 Ocak", "6 ocaktaki", "6 ocak'taki", "10 Ocak'a")
        Matcher mTrMonth = Pattern.compile("\\b(0?[1-9]|[12]\\d|3[01])\\s*(ocak|subat|mart|nisan|mayis|haziran|temmuz|agustos|eylul|ekim|kasim|aralik)([a-z'’]*)(?:\\s+(20\\d{2})([a-z'’]*))?").matcher(low);
        while (mTrMonth.find()) {
            int day = Integer.parseInt(mTrMonth.group(1));
            String monStr = mTrMonth.group(2);
            String suf = (mTrMonth.group(3) != null ? mTrMonth.group(3) : "") + (mTrMonth.group(5) != null ? mTrMonth.group(5) : "");
            int monIdx = -1;
            for (int i = 0; i < TR_MONTH_KEYS.length; i++) {
                if (TR_MONTH_KEYS[i].equals(monStr)) { monIdx = i; break; }
            }
            if (monIdx >= 0) {
                Calendar c = (Calendar) now.clone();
                int yr = mTrMonth.group(4) != null ? Integer.parseInt(mTrMonth.group(4)) : now.get(Calendar.YEAR);
                c.set(Calendar.YEAR, yr);
                c.set(Calendar.MONTH, monIdx);
                c.set(Calendar.DAY_OF_MONTH, Math.min(day, c.getActualMaximum(Calendar.DAY_OF_MONTH)));
                if (mTrMonth.group(4) == null && fmtDate(c).compareTo(todayIso) < 0) c.add(Calendar.YEAR, 1);
                String tailAfter = low.substring(mTrMonth.end()).trim();
                boolean isSrc = suf.contains("ki") || tailAfter.startsWith("tarihindeki") || tailAfter.startsWith("gunundeki") || tailAfter.startsWith("gunku");
                out.add(new DateMatch(fmtDate(c), isSrc, mTrMonth.start(), mTrMonth.end()));
            }
        }

        // 3) ISO dates
        Matcher mIso = Pattern.compile("\\b(20\\d{2})-(0?[1-9]|1[0-2])-(0?[1-9]|[12]\\d|3[01])([a-z'’]*)").matcher(low);
        while (mIso.find()) {
            Calendar c = (Calendar) now.clone();
            c.set(Calendar.YEAR, Integer.parseInt(mIso.group(1)));
            c.set(Calendar.MONTH, Integer.parseInt(mIso.group(2)) - 1);
            c.set(Calendar.DAY_OF_MONTH, Integer.parseInt(mIso.group(3)));
            out.add(new DateMatch(fmtDate(c), mIso.group(4).contains("ki"), mIso.start(), mIso.end()));
        }

        // 4) Numeric dates ("15.01.2027", "15/01")
        Matcher mNum = Pattern.compile("(?<!saat\\s)\\b(0?[1-9]|[12]\\d|3[01])[./-](0?[1-9]|1[0-2])(?:[./-](20\\d{2}))?([a-z'’]*)").matcher(low);
        while (mNum.find()) {
            String rawNum = mNum.group(0);
            boolean looksLikeClock = mNum.group(3) == null && (low.contains("saat " + rawNum) || low.contains("sabah " + rawNum) || low.contains("aksam " + rawNum));
            if (looksLikeClock) continue;
            Calendar c = (Calendar) now.clone();
            int day = Integer.parseInt(mNum.group(1));
            int mon = Integer.parseInt(mNum.group(2)) - 1;
            int yr = mNum.group(3) != null ? Integer.parseInt(mNum.group(3)) : now.get(Calendar.YEAR);
            c.set(Calendar.YEAR, yr);
            c.set(Calendar.MONTH, mon);
            c.set(Calendar.DAY_OF_MONTH, Math.min(day, c.getActualMaximum(Calendar.DAY_OF_MONTH)));
            if (mNum.group(3) == null && fmtDate(c).compareTo(todayIso) < 0) c.add(Calendar.YEAR, 1);
            out.add(new DateMatch(fmtDate(c), mNum.group(4).contains("ki"), mNum.start(), mNum.end()));
        }

        // 5) Weekdays ("cuma", "cumaya", "cuma günkü")
        String[] wds = {"pazar", "pazartesi", "sali", "carsamba", "persembe", "cuma", "cumartesi"};
        for (int i = 0; i < wds.length; i++) {
            Matcher mw = Pattern.compile("\\b" + wds[i] + "([a-z'’]*)(?:\\s+gun[a-z'’]*)?").matcher(low);
            while (mw.find()) {
                if (i == 0 && low.substring(mw.start()).startsWith("pazartesi")) continue;
                int beforeIdx = Math.max(0, mw.start() - 4);
                if (low.substring(beforeIdx, mw.start()).contains("her ")) continue;
                Calendar c = (Calendar) now.clone();
                int targetCalDow = i + 1;
                int diff = (targetCalDow - now.get(Calendar.DAY_OF_WEEK) + 7) % 7;
                if (diff == 0) diff = 7;
                if (low.contains("haftaya") && diff < 5) diff += 7;
                c.add(Calendar.DAY_OF_YEAR, diff);
                String seg = mw.group(0);
                out.add(new DateMatch(fmtDate(c), seg.contains("ki") || seg.contains("gunku"), mw.start(), mw.end()));
            }
        }

        // Sort by position in sentence (earliest first)
        out.sort((a, b) -> Integer.compare(a.start, b.start));
        return out;
    }

    private static String trSoftStem(String w) {
        if (w == null || w.length() < 3) return w != null ? w : "";
        char last = w.charAt(w.length() - 1);
        if (last == 'k') return w.substring(0, w.length() - 1) + "g";
        if (last == 'p') return w.substring(0, w.length() - 1) + "b";
        if (last == 't') return w.substring(0, w.length() - 1) + "d";
        return w;
    }

    private static int findTitlePosInNorm(String msgNorm, String titleNorm) {
        if (msgNorm == null || titleNorm == null || titleNorm.isEmpty()) return -1;
        int exact = msgNorm.indexOf(" " + titleNorm + " ");
        if (exact >= 0) return exact;
        if (titleNorm.length() >= 3) {
            int pref = msgNorm.indexOf(" " + titleNorm);
            if (pref >= 0) return pref;
            String soft = trSoftStem(titleNorm);
            if (!soft.equals(titleNorm)) {
                int sp = msgNorm.indexOf(" " + soft);
                if (sp >= 0) return sp;
            }
        }
        return -1;
    }

    private static JSONObject findExistingPlanInMessage(String msg, JSONArray plansList, String preferredDateIso) {
        if (plansList == null || plansList.length() == 0) return null;
        String low = foldTr(msg);
        String msgNorm = " " + low.replaceAll("[^a-z0-9]+", " ").trim() + " ";
        // Find where the "new value" clause begins (so in "Melih'in adını Ahmet yap", Melih beats Ahmet!)
        int pivotPos = msgNorm.length();
        String[] pivots = {" adini ", " ismini ", " basligini ", " yerine ", " olarak "};
        for (String pv : pivots) {
            int idx = msgNorm.indexOf(pv);
            if (idx >= 0 && idx < pivotPos) pivotPos = idx;
        }

        JSONObject best = null;
        int bestScore = 0;
        for (int i = 0; i < plansList.length(); i++) {
            JSONObject p = plansList.optJSONObject(i);
            if (p == null) continue;
            String title = p.optString("title", "").trim();
            String pDate = p.optString("date", "").trim();
            String tNorm = foldTr(title).replaceAll("[^a-z0-9]+", " ").trim();
            if (tNorm.isEmpty()) continue;

            // Avoid matching generic "hatirlatma" unless user explicitly wrote "hatirlatma adli/olan/isimli"
            boolean isGenericTitle = tNorm.equals("hatirlatma") || tNorm.equals("plan") || tNorm.equals("alarm");
            int sc = 0;
            int matchPos = -1;

            if (isGenericTitle) {
                if (low.contains("hatirlatma olan") || low.contains("hatirlatma adli") || low.contains("hatirlatma isimli")
                        || low.contains("adi hatirlatma")) {
                    sc = 25;
                    matchPos = 0;
                }
            } else {
                int pos = findTitlePosInNorm(msgNorm, tNorm);
                if (pos >= 0) {
                    sc = 40 + Math.min(20, tNorm.length());
                    matchPos = pos;
                } else {
                    String[] toks = tNorm.split("\\s+");
                    int hitToks = 0;
                    int firstTokPos = Integer.MAX_VALUE;
                    for (String tk : toks) {
                        if (tk.length() < 3) continue;
                        int tp = findTitlePosInNorm(msgNorm, tk);
                        if (tp >= 0) {
                            hitToks++;
                            if (tp < firstTokPos) firstTokPos = tp;
                        }
                    }
                    if (hitToks > 0 && (toks.length == 1 || hitToks >= Math.max(1, (toks.length + 1) / 2))) {
                        sc = 18 * hitToks;
                        matchPos = firstTokPos;
                    }
                }
            }

            if (sc > 0) {
                if (matchPos >= 0 && matchPos < pivotPos) sc += 30;
                else if (matchPos >= pivotPos) sc -= 20;
                if (preferredDateIso != null && !preferredDateIso.isEmpty() && preferredDateIso.equals(pDate)) {
                    sc += 25;
                }
                if (sc > bestScore) {
                    bestScore = sc;
                    best = p;
                }
            }
        }

        if (best != null) return best;
        // Fallback: if user pointed to a source date (e.g. "6 Ocak'taki hatırlatmayı 10 Ocak'a al"), pick plan on that date
        if (preferredDateIso != null && !preferredDateIso.isEmpty()) {
            for (int i = 0; i < plansList.length(); i++) {
                JSONObject p = plansList.optJSONObject(i);
                if (p != null && preferredDateIso.equals(p.optString("date", "").trim())) {
                    return p;
                }
            }
        }
        return null;
    }

    private static boolean isBulkPlanScopeCue(String low) {
        if (low == null || low.isEmpty()) return false;
        return low.contains("tum ") || low.contains("tumu") || low.contains("butun")
                || low.contains("hepsi") || low.contains("toplu") || low.contains("her bir")
                || low.contains("hatirlatmalari") || low.contains("hatirlatmlari")
                || low.contains("planlari") || low.contains("alarmlari")
                || low.contains("maclari") || low.contains("maclarini") || low.contains("maclarin");
    }

    private static String extractBulkTargetKeyword(String msg) {
        if (msg == null) return "";
        String s = stripAutoDeletePhrase(msg);
        s = s.replaceAll("(?i)\\b(toplu\\s*olarak|topluca|toplu|hepsi[a-zçğıöşü]*|t[üu]m[a-zçğıöşü]*|b[üu]t[üu]n|s[üu]resi|ge[çc]ince|ge[çc]tikten|bitince|sonra|otomatik|olarak|silinsin|silinecek|[şs]ekilde|ayarla\\w*|de[ğg]i[şs]tir\\w*|d[üu]zelt\\w*|d[üu]zenle\\w*|g[üu]ncelle\\w*|kapat\\w*|a[çc]\\w*|her\\s*bir\\w*|mevcut|olan|bug[üu]nk[üu]|bug[üu]n|yar[ıi]nk[ıi]|yar[ıi]n|ma[çc]lar[a-zçğıöşü]*|ma[çc][ıi]?|acil|i[şs]|market|ki[şs]isel|al[ıi][şs]kanl[ıi]k)\\b", " ");
        s = cleanPlanDeleteTarget(s);
        s = s.replaceAll("(?i)['’](?:n[ıiuü]n|[ıiuü]n|y[ıiuü]|y[ae]|d[ae]|t[ae]|[ıiuü])\\b", "");
        s = s.replaceAll("\\s+", " ").trim();
        return s.length() < 2 ? "" : s;
    }

    private static String detectBulkCategoryFilter(String low) {
        if (low == null) return "";
        if ((low.contains("acil ") || low.contains("acil hatirlat")) && !low.contains("acil yap") && !low.contains("acil olsun")) return "urgent";
        if ((low.contains("is hatirlat") || low.contains("is plan")) && !low.contains("is plani yap")) return "work";
        if ((low.contains("market ") || low.contains("alisveris ")) && !low.contains("market kategori")) return "shop";
        if ((low.contains("aliskanlik ") || low.contains("rutin ")) && !low.contains("aliskanlik yap") && !low.contains("rutin yap")) return "habit";
        if (low.contains("kisisel ") && !low.contains("kisisel yap")) return "personal";
        return "";
    }

    private static boolean isPlanEditIntent(String msg, String low, JSONArray plansList) {
        if (low == null || low.isEmpty()) return false;
        if (mentionsEmailIntent(low) || wantsExplicitComposerUi(low)) return false;
        if (low.contains("tema") || low.contains("rengi") || low.contains("sesli yanit") || low.contains("titresim")
                || low.contains("otomatik ceviri") || low.contains("watch") || low.contains("akilli saat")
                || low.contains("yedek") || low.contains("cop kutusu") || low.contains("geri al")
                || low.contains("kopyala") || low.contains("cogalt") || low.contains("geciken")
                || low.contains("gecikmis") || low.contains("dunden kalan") || low.contains("sayac")
                || low.contains("zamanlayici") || low.contains("pomodoro") || low.contains("hava durumu")
                || low.contains("yazi tura") || low.contains("zar at") || low.contains("istatistik")
                || low.contains("komutlar")) return false;
        if (low.contains("guncelleme") && !low.contains("hatirlat") && !low.contains("plan")) return false;
        if (low.contains("takip") || low.contains("youtube") || low.contains("kanal") || low.contains("gundem") || low.contains("haber")) {
            return false;
        }
        if (mentionsXPlatform(low) || isMemoryDeleteIntent(low) || isMemorySaveOrQueryCue(low)) {
            return false;
        }
        if (low.contains("gorev") && !low.contains("hatirlat") && !low.contains("plan") && !low.contains("alarm")) {
            return false;
        }
        if (low.contains("nasil") || low.contains("nedir") || low.contains("ne zaman") || low.contains("kac tane")
                || low.contains("neler var") || low.contains("ne var") || low.contains("goster") || low.contains("listele")
                || low.contains("var mi") || low.contains("oku")) return false;

        boolean subDelete = isSubFieldDelete(low);
        if (isDeleteOrClearVerb(low) && !subDelete && !low.contains("yerine") && !EDIT_VERB_PAT.matcher(low).find()) {
            return false;
        }

        boolean hasEditVerb = EDIT_VERB_PAT.matcher(low).find();
        boolean hasPossessiveAttr = (Pattern.compile("\\bsaati(?:ni)?\\b").matcher(low).find() || low.contains("tarihini")
                || low.contains("gununu") || low.contains("adini ") || low.contains("ismini ")
                || low.contains("basligini") || low.contains("notunu") || low.contains("notuna")
                || low.contains("alarmini") || low.contains("alarmi ") || low.contains("tekrarini")
                || low.contains("kategorisini")) && !low.contains("adinda") && !low.contains("isminde");
        boolean hasNoteAppend = low.contains("notuna") || (low.contains("not ekle") && (low.contains("hatirlatmasina") || low.contains("planina") || isContextualPlanRef(low) || findExistingPlanInMessage(msg, plansList, null) != null));
        boolean hasRemNoun = REMINDER_NOUN_PAT.matcher(low).find();
        boolean hasAccusativePlan = low.contains("hatirlatmasini") || low.contains("hatirlatmayi") || low.contains("hatirlatmasina")
                || low.contains("hatirlatmanin") || low.contains("planini") || low.contains("plani ") || low.contains("planin ");
        JSONObject existingMatch = findExistingPlanInMessage(msg, plansList, null);

        if (subDelete || hasNoteAppend) return true;
        if (hasEditVerb && (hasRemNoun || hasPossessiveAttr || isContextualPlanRef(low) || existingMatch != null)) return true;
        if (hasPossessiveAttr && (hasRemNoun || isContextualPlanRef(low) || existingMatch != null
                || low.contains("yap") || low.contains("olsun") || low.contains("al") || low.contains("cek") || low.contains("kapat") || low.contains("ac"))) {
            return true;
        }
        // Existing reminder modified with natural Turkish ("Melih'i akşam 8 yap", "Dişçiyi 10 Ocak'a al", "Melih'i her gün yap", "Melih'i saatsiz yap", "Melih'i Ahmet yap", "tüm hatırlatmaları süresi geçince sil")
        boolean hasExplicitAddOnly = Pattern.compile("(?:^|[^a-z])(ekle\\w*|kur\\w*|olustur\\w*)").matcher(low).find() && !low.contains("notuna") && !low.contains("not ekle");
        int autoDelCue = extractAutoDeleteAfterMinutes(msg);
        boolean wantsBulk = isBulkPlanScopeCue(low);
        if (autoDelCue != -1 && !hasExplicitAddOnly) {
            return true;
        }
        if (!hasExplicitAddOnly && (existingMatch != null || hasAccusativePlan || isContextualPlanRef(low) || wantsBulk)) {
            boolean hasModCue = low.contains("yap") || low.contains("olsun") || low.contains("al") || low.contains("cek")
                    || low.contains("yerine") || low.contains("saatsiz") || low.contains("alarmsiz")
                    || low.contains("her gun") || low.contains("hafta ici") || low.contains("acil")
                    || low.contains("kategoris") || low.contains("saate gonder");
            if (hasModCue) return true;
        }
        return false;
    }

    private static JSONObject inferPlanEditAction(String msg, JSONArray plansList) {
        try {
            String low = foldTr(msg);
            if (!isPlanEditIntent(msg, low, plansList)) return null;

            // 1) Analyze dates (supports two-date moves like "6 Ocak'taki hatırlatmayı 10 Ocak'a al"!)
            List<DateMatch> dates = extractAllTurkishExplicitDates(msg);
            String sourceDate = "";
            String newDate = "";
            if (dates.size() >= 2) {
                sourceDate = dates.get(0).iso;
                newDate = dates.get(dates.size() - 1).iso;
            } else if (dates.size() == 1) {
                if (dates.get(0).isSource) sourceDate = dates.get(0).iso;
                else newDate = dates.get(0).iso;
            }

            // 2) Resolve target reminder(s): BULK scope (all / today / tomorrow / date / category / allMatches by keyword) OR single existing plan / contextual last_added
            boolean wantsBulk = isBulkPlanScopeCue(low);
            JSONObject matchedPlan = findExistingPlanInMessage(msg, plansList, sourceDate);
            JSONObject act = new JSONObject().put("type", "EDIT_PLAN");
            String matchedOldTitle = "";

            if (wantsBulk) {
                act.put("allMatches", true);
                String bulkKw = extractBulkTargetKeyword(msg);
                String bulkCat = detectBulkCategoryFilter(low);
                if (!bulkKw.isEmpty()) {
                    act.put("scope", "match");
                    act.put("target", bulkKw);
                } else if (low.contains("bugunku") || (low.contains("bugun") && sourceDate.equals(fmtDate(Calendar.getInstance())))) {
                    act.put("scope", "today");
                    act.put("target", "");
                } else if (low.contains("yarinki")) {
                    act.put("scope", "tomorrow");
                    act.put("target", "");
                } else if (!sourceDate.isEmpty()) {
                    act.put("scope", "date");
                    act.put("target", "");
                    act.put("matchDate", sourceDate);
                } else if (!bulkCat.isEmpty()) {
                    act.put("scope", "category");
                    act.put("catFilter", bulkCat);
                    act.put("target", "");
                } else {
                    act.put("scope", "all");
                    act.put("target", "");
                }
            } else if (matchedPlan != null) {
                act.put("scope", "match");
                act.put("target", matchedPlan.optString("id", matchedPlan.optString("title", "")));
                matchedOldTitle = matchedPlan.optString("title", "");
            } else if (isContextualPlanRef(low)) {
                act.put("scope", "last_added");
                act.put("target", "");
            } else if (!sourceDate.isEmpty() && !hasExplicitNamedTargetBeforeEdit(msg)) {
                act.put("scope", "match");
                act.put("target", "");
                act.put("matchDate", sourceDate);
            } else {
                String inferredTarget = extractEditTargetPhrase(msg);
                if (!inferredTarget.isEmpty()) {
                    act.put("scope", "match");
                    act.put("target", inferredTarget);
                } else {
                    act.put("scope", "last_added");
                    act.put("target", "");
                }
            }
            if (!sourceDate.isEmpty()) act.put("matchDate", sourceDate);

            boolean hasAnyChange = false;

            // 3) Date update
            if (!newDate.isEmpty() && !newDate.equals(sourceDate)) {
                act.put("date", newDate);
                hasAnyChange = true;
            }

            // 4) Time / Snooze / Alarm off-on update
            boolean wantsAlarmOff = low.contains("saatsiz") || low.contains("alarmsiz")
                    || ((low.contains("alarmi") || low.contains("alarmini")) && (low.contains("kapat") || low.contains("sil") || low.contains("kaldir") || low.contains("iptal")));
            if (wantsAlarmOff) {
                act.put("hasAlarm", false);
                hasAnyChange = true;
            } else {
                Matcher mMin = Pattern.compile("\\b(\\d{1,3})\\s*(dk|dakika)\\s*(?:ertele|otele|sonra|ileri)").matcher(low);
                Matcher mHr = Pattern.compile("\\b(\\d{1,2})\\s*(sa|saat)\\s*(?:ertele|otele|sonra|ileri)").matcher(low);
                if (mMin.find()) {
                    act.put("snoozeMinutes", Integer.parseInt(mMin.group(1)));
                    hasAnyChange = true;
                } else if (mHr.find()) {
                    act.put("snoozeMinutes", Integer.parseInt(mHr.group(1)) * 60);
                    hasAnyChange = true;
                } else {
                    List<String> extractedTimes = extractTurkishTimes(msg, Calendar.getInstance());
                    if (!extractedTimes.isEmpty()) {
                        JSONArray ts = new JSONArray();
                        for (String hm : extractedTimes) ts.put(hm);
                        act.put("times", ts);
                        hasAnyChange = true;
                    }
                }
            }

            // 5) Note update (clear / append / set)
            if ((low.contains("notunu") || low.contains("notu ")) && (low.contains("sil") || low.contains("kaldir") || low.contains("temizle"))) {
                act.put("clearNote", true);
                hasAnyChange = true;
            } else {
                Matcher mNote = Pattern.compile("(?i)(?:notuna|notunu|not\\s+ekle|not\\s+yaz)\\s*[:\\-]?\\s*(.+?)(?:\\s+(?:ekle\\w*|yaz\\w*|yap\\w*|olsun|olarak\\s+de[ğg]i[şs]tir\\w*|de[ğg]i[şs]tir\\w*|g[üu]ncelle\\w*))?\\s*$").matcher(msg);
                if (mNote.find()) {
                    String noteTxt = mNote.group(1).trim().replaceAll("^[:\\-–—\"'“”]+|[\"'“”]+$", "").trim();
                    if (!noteTxt.isEmpty()) {
                        if (low.contains("notuna") || low.contains("not ekle")) act.put("appendNote", noteTxt);
                        else act.put("note", noteTxt);
                        hasAnyChange = true;
                    }
                }
            }

            // 6) Repeat update
            if (low.contains("her gun")) { act.put("repeat", "daily"); hasAnyChange = true; }
            else if (low.contains("hafta ici")) { act.put("repeat", "weekdays"); hasAnyChange = true; }
            else if (low.contains("tek sefer") || low.contains("tekrari kapat") || low.contains("tekrarini kapat") || low.contains("tekrari kaldir") || low.contains("sadece bir kez")) {
                act.put("repeat", "once");
                hasAnyChange = true;
            }

            // 7) Category update
            if (low.contains("acil yap") || low.contains("acil olsun") || low.contains("acil kategori")) { act.put("cat", "urgent"); hasAnyChange = true; }
            else if (low.contains("is kategori") || low.contains("is plani yap")) { act.put("cat", "work"); hasAnyChange = true; }
            else if (low.contains("market kategori") || low.contains("alisveris kategori")) { act.put("cat", "shop"); hasAnyChange = true; }
            else if (low.contains("aliskanlik yap") || low.contains("aliskanlik kategori") || low.contains("rutin yap")) { act.put("cat", "habit"); hasAnyChange = true; }
            else if (low.contains("kisisel kategori") || low.contains("kisisel yap")) { act.put("cat", "personal"); hasAnyChange = true; }

            // 8) Watch toggle update
            if (low.contains("saate gonderme") || low.contains("saatte calmasin")) { act.put("sendToWatch", false); hasAnyChange = true; }
            else if (low.contains("saate de gonder") || low.contains("saate gonder")) { act.put("sendToWatch", true); hasAnyChange = true; }

            // 8b) Auto-delete delay update ("süresi geçtikten 2 saat sonra silinecek şekilde ayarla", "otomatik silmeyi kapat")
            int editAutoDel = extractAutoDeleteAfterMinutes(msg);
            if (editAutoDel == -2) {
                act.put("autoDelete", false);
                act.put("autoDeleteAfterMin", -1);
                hasAnyChange = true;
            } else if (editAutoDel >= 0) {
                act.put("autoDelete", true);
                act.put("autoDeleteAfterMin", editAutoDel);
                hasAnyChange = true;
            }

            // 9) Rename / New Title extraction ("adını Ahmet yap", "Melih'i Ahmet olarak değiştir", "Melih yerine Ahmet yap")
            String newTitle = extractNewTitleForEdit(msg, matchedOldTitle, hasAnyChange);
            if (!newTitle.isEmpty() && !foldTr(newTitle).equals(foldTr(matchedOldTitle))) {
                act.put("newTitle", newTitle);
                hasAnyChange = true;
            }

            return hasAnyChange ? act : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static boolean hasExplicitNamedTargetBeforeEdit(String msg) {
        String t = extractEditTargetPhrase(msg);
        return !t.isEmpty();
    }

    private static String extractEditTargetPhrase(String msg) {
        if (msg == null) return "";
        String s = msg;
        // Take everything BEFORE the first attribute/edit pivot if present
        Matcher mPiv = Pattern.compile("(?i)\\b(?:ad[ıi]n[ıi]|ismini|ba[şs]l[ıi][ğg][ıi]n[ıi]|saatini|tarihini|g[üu]n[üu]n[üu]|notunu|notuna|alarm[ıi]n[ıi]|tekrar[ıi]n[ıi]|kategorisini|yerine|olarak\\s+de[ğg]i[şs]tir|de[ğg]i[şs]tir|d[üu]zelt|d[üu]zenle|g[üu]ncelle|ertele|ta[şs][ıi])\\b").matcher(s);
        if (mPiv.find() && mPiv.start() > 0) {
            s = s.substring(0, mPiv.start());
        }
        s = cleanPlanDeleteTarget(s);
        // Strip trailing Turkish possessive/genitive/accusative suffixes on standalone words ("Melih'in" -> "Melih")
        s = s.replaceAll("(?i)['’](?:n[ıiuü]n|[ıiuü]n|y[ıiuü]|y[ae]|d[ae]|t[ae]|[ıiuü])\\b", "").trim();
        return s;
    }

    private static String extractNewTitleForEdit(String msg, String matchedOldTitle, boolean alreadyHasOtherChange) {
        if (msg == null) return "";
        // Pattern A: explicit "adını / ismini / başlığını <NEW> yap/olsun/değiştir"
        Matcher mA = Pattern.compile("(?i)(?:ad[ıi]n[ıi]|ismini|ba[şs]l[ıi][ğg][ıi]n[ıi])\\s+(.+?)(?:\\s+(?:olarak\\s+)?(?:yap\\w*|olsun|de[ğg]i[şs]tir\\w*|d[üu]zelt\\w*|d[üu]zenle\\w*|g[üu]ncelle\\w*|koy\\w*)|,|\\s+ve\\s+|\\s+saat|\\s+tarih|$)").matcher(msg);
        if (mA.find()) {
            String cand = cleanPlanTitle(mA.group(1));
            if (!cand.isEmpty()) return cand;
        }
        // Pattern B: "yerine <NEW> yap/olsun"
        Matcher mB = Pattern.compile("(?i)\\byerine\\s+(.+?)(?:\\s+(?:yap\\w*|olsun|koy\\w*|yaz\\w*|de[ğg]i[şs]tir\\w*)|,|\\s+ve\\s+|$)").matcher(msg);
        if (mB.find()) {
            String cand = cleanPlanTitle(mB.group(1));
            if (!cand.isEmpty()) return cand;
        }
        // Pattern C: "<NEW> olarak değiştir/düzelt/güncelle/yap" (only when NOT a time/date/category/repeat edit)
        if (!alreadyHasOtherChange) {
            Matcher mC = Pattern.compile("(?i)(?:hat[ıilr]{1,5}at\\w*|plan\\w*|alarm\\w*|onu|bunu)\\s+(.+?)\\s+(?:olarak\\s+(?:de[ğg]i[şs]tir\\w*|d[üu]zelt\\w*|d[üu]zenle\\w*|g[üu]ncelle\\w*|yap\\w*)|diye\\s+de[ğg]i[şs]tir\\w*|yap\\w*|olsun)").matcher(msg);
            if (mC.find()) {
                String seg = mC.group(1);
                if (matchedOldTitle != null && !matchedOldTitle.isEmpty()) {
                    seg = seg.replaceAll("(?i)" + Pattern.quote(matchedOldTitle) + "[a-zçğıöşü'’]*", " ");
                }
                String cand = cleanPlanTitle(seg);
                if (!cand.isEmpty() && !foldTr(cand).matches("^(?:acil|is|market|kisisel|aliskanlik|rutin|her gun|hafta ici|tek sefer|saatsiz|alarmsiz)$")) {
                    return cand;
                }
            }
            // Pattern D: "<matchedOldTitle>'i <NEW> yap / olarak değiştir"
            if (matchedOldTitle != null && !matchedOldTitle.isEmpty()) {
                Matcher mD = Pattern.compile("(?i)" + Pattern.quote(matchedOldTitle) + "[a-zçğıöşü'’]*\\s+(.+?)\\s+(?:olarak\\s+)?(?:de[ğg]i[şs]tir\\w*|d[üu]zelt\\w*|g[üu]ncelle\\w*|yap\\w*|olsun)").matcher(msg);
                if (mD.find()) {
                    String cand = cleanPlanTitle(mD.group(1));
                    if (!cand.isEmpty() && !foldTr(cand).matches("^(?:acil|is|market|kisisel|aliskanlik|rutin|her gun|hafta ici|tek sefer|saatsiz|alarmsiz)$")) {
                        return cand;
                    }
                }
            }
        }
        return "";
    }

    private static JSONObject inferContextualAppAction(String msg) {
        return inferContextualAppAction(msg, null);
    }

    private static JSONObject inferContextualAppAction(String msg, JSONArray plansList) {
        try {
            String low = foldTr(msg);
            // 1) Undo delete / restore trash
            if (low.contains("geri al") || low.contains("geri getir") || low.contains("yanlislikla sil") || low.contains("sildigimi")) {
                boolean all = low.contains("hepsi") || low.contains("tum");
                return new JSONObject().put("type", "UNDO_DELETE").put("target", all ? "all" : "last");
            }
            if (low.contains("cop kutusu") && (low.contains("bosalt") || low.contains("temizle") || low.contains("sil"))) {
                return new JSONObject().put("type", "EMPTY_TRASH");
            }
            // 1b) Direct tab navigation ("görevlere geç", "ayarları aç", "planlara git")
            if (low.contains("ac") || low.contains("git") || low.contains("gec")) {
                if (low.contains("gorevler")) return new JSONObject().put("type", "NAVIGATE_TAB").put("tab", "missions");
                if (low.contains("ayarlar")) return new JSONObject().put("type", "NAVIGATE_TAB").put("tab", "settings");
                if (low.contains("planlar") && !low.contains("sil") && !low.contains("temizle")) return new JSONObject().put("type", "NAVIGATE_TAB").put("tab", "all");
                if (low.contains("bildirimler") && !low.contains("temizle") && !low.contains("sil")) return new JSONObject().put("type", "NAVIGATE_TAB").put("tab", "notifs");
            }
            if (low.contains("saat") && (low.contains("bagli mi") || low.contains("sarj") || low.contains("pil") || low.contains("durum"))) {
                return new JSONObject().put("type", "CHECK_WATCH_STATUS");
            }
            if ((low.contains("saat") || low.contains("watch")) && (low.contains("bagla") || low.contains("tara") || low.contains("eslestir"))) {
                return new JSONObject().put("type", "CONNECT_WATCH");
            }
            // 3) Notifications & Google Calendar
            if (low.contains("bildirim") && (low.contains("temizle") || low.contains("sil") || low.contains("bosalt"))) {
                String trg = low.contains("google") ? "google" : (low.contains("kasa") ? "vault" : "all");
                return new JSONObject().put("type", "CLEAR_NOTIFICATIONS").put("target", trg);
            }
            if (low.contains("bildirim") && (low.contains("bak") || low.contains("kontrol") || low.contains("goster") || low.contains("neler") || low.contains("var mi") || low.contains("oku"))) {
                return new JSONObject().put("type", "CHECK_NOTIFICATIONS").put("query", "");
            }
            if (low.contains("google takvim") && (low.contains("senkron") || low.contains("cek") || low.contains("guncelle") || low.contains("yenile"))) {
                return new JSONObject().put("type", "SYNC_GOOGLE_CALENDAR");
            }
            // 4) Existing reminder edit / contextual reschedule / complete (works by plan name, date, OR "onu / az önce eklediğimiz"!)
            JSONObject smartEdit = inferPlanEditAction(msg, plansList);
            if (smartEdit != null) return smartEdit;
            if (isContextualPlanRef(low) && (low.contains("tamamla") || low.contains("bitti") || low.contains("yapildi") || low.contains("isaretle"))) {
                boolean done = !low.contains("tamamlanmadi") && !low.contains("yapilmadi");
                return new JSONObject().put("type", "COMPLETE_PLAN").put("scope", "last_added").put("done", done);
            }
            // 5) Missions pause / resume / sync
            if ((low.contains("duraklat") || low.contains("durdur") || low.contains("devam et")) && (low.contains("gorev") || low.contains("takip") || low.contains("youtube") || low.contains("mac"))) {
                boolean en = low.contains("devam");
                String q = msg.replaceAll("(?i)(görevini|gorevini|görevi|gorevi|takibini|takibi|duraklat|durdur|devam\\s*ettir|devam\\s*et|lütfen)", "").trim();
                if (!q.isEmpty()) return new JSONObject().put("type", "TOGGLE_MISSION").put("query", q).put("enabled", en);
            }
            if ((low.contains("gorevleri") || low.contains("takipleri")) && (low.contains("tara") || low.contains("guncelle") || low.contains("yenile"))) {
                return new JSONObject().put("type", "SYNC_MISSIONS");
            }
            // 6) App preferences (voice, sound, vibration, update, backup)
            if (low.contains("guncelleme") && (low.contains("kontrol") || low.contains("var mi") || low.contains("bak") || low.contains("yukle"))) {
                return new JSONObject().put("type", "CHECK_UPDATE");
            }
            if (low.contains("yedekle") || low.contains("yedek al")) {
                return new JSONObject().put("type", "EXPORT_BACKUP");
            }
            if (low.contains("sesli yanit") || low.contains("sesini kapat") || low.contains("sesini ac") || low.contains("sessize al")) {
                boolean on = (low.contains("ac") || low.contains("etkin")) && !low.contains("kapat") && !low.contains("sessiz");
                return new JSONObject().put("type", "SET_APP_PREF").put("autoSpeak", on);
            }
            if (low.contains("titresim") && (low.contains("ac") || low.contains("kapat"))) {
                return new JSONObject().put("type", "SET_APP_PREF").put("vibrate", low.contains("ac") && !low.contains("kapat"));
            }
            if (low.contains("otomatik ceviri") && (low.contains("ac") || low.contains("kapat"))) {
                return new JSONObject().put("type", "SET_APP_PREF").put("autoTranslateMail", low.contains("ac") && !low.contains("kapat"));
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static JSONObject executeToggleMission(Context ctx, String query, Boolean desiredEnabled) {
        JSONObject out = new JSONObject();
        try {
            JSONArray trks = M11TrackerStore.getTrackers(ctx);
            String qf = foldTr(query);
            for (int i = 0; i < trks.length(); i++) {
                JSONObject t = trks.optJSONObject(i);
                if (t == null) continue;
                String nm = foldTr(t.optString("name", "") + " " + t.optString("query", ""));
                if (nm.contains(qf) || qf.contains(foldTr(t.optString("name", "")))) {
                    boolean cur = t.optBoolean("enabled", true);
                    boolean next = desiredEnabled != null ? desiredEnabled : !cur;
                    if (cur != next) {
                        M11TrackerStore.toggleTrackerEnabled(ctx, t.optString("id"));
                    }
                    out.put("ok", true);
                    out.put("summary", (next ? "▶️ Görev devam ettiriliyor: " : "⏸️ Görev duraklatıldı: ") + t.optString("name"));
                    return out;
                }
            }
            out.put("ok", false);
            out.put("summary", "⚠️ \"" + query + "\" adında aktif bir M11 görevi bulunamadı.");
        } catch (Exception e) {
            try { out.put("ok", false); out.put("summary", "⚠️ Görev güncellenemedi."); } catch (Exception ignored) {}
        }
        return out;
    }

    private static String executeCheckNotifications(Context ctx, String query) {
        try {
            JSONArray vault = new JSONArray(NotificationVaultStore.getStoredJson(ctx));
            JSONArray gNotifs = new JSONArray(GoogleAccountManager.getGoogleNotificationsJson(ctx));
            JSONArray gCal = new JSONArray(GoogleAccountManager.getCachedCalendarEventsJson(ctx));
            StringBuilder sb = new StringBuilder();
            if (gNotifs.length() > 0) {
                sb.append("🔵 Son Google Bildirimlerin (").append(gNotifs.length()).append("):\n");
                for (int i = 0; i < Math.min(5, gNotifs.length()); i++) {
                    JSONObject n = gNotifs.optJSONObject(i);
                    if (n != null) sb.append("• ").append(n.optString("title")).append(": ").append(n.optString("body")).append("\n");
                }
            }
            if (vault.length() > 0) {
                if (sb.length() > 0) sb.append("\n");
                sb.append("🔔 7 Günlük Bildirim Kasası (").append(vault.length()).append("):\n");
                for (int i = 0; i < Math.min(6, vault.length()); i++) {
                    JSONObject v = vault.optJSONObject(i);
                    if (v != null) sb.append("• ").append(v.optString("appName", "Plan")).append(" — ").append(v.optString("title")).append("\n");
                }
            }
            if (gCal.length() > 0) {
                if (sb.length() > 0) sb.append("\n");
                sb.append("📅 Yaklaşan Google Takvim Etkinlikleri (").append(gCal.length()).append("):\n");
                for (int i = 0; i < Math.min(5, gCal.length()); i++) {
                    JSONObject c = gCal.optJSONObject(i);
                    if (c != null) sb.append("• ").append(c.optString("title")).append(" (").append(c.optString("dateText", "")).append(")\n");
                }
            }
            if (sb.length() == 0) return "🔔 Şu an kayıtlı yeni bir bildirim veya Google Takvim etkinliği yok.";
            return sb.toString().trim();
        } catch (Exception e) {
            return "⚠️ Bildirimler okunurken hata oldu: " + e.getMessage();
        }
    }

    private static String executeCheckWatchStatus(Context ctx) {
        try {
            JSONObject w = new JSONObject(WatchBridgeHelper.getWatchStatusJson(ctx));
            String name = w.optString("boundName", w.optString("connectedName", ""));
            boolean conn = w.optBoolean("connected", false);
            int bat = w.optInt("battery", -1);
            boolean enabled = w.optBoolean("enabled", true);
            boolean btOn = w.optBoolean("bluetoothEnabled", false);
            if (!btOn) return "⌚ Telefonun Bluetooth'u şu an kapalı. Açarsan saatini hemen bağlayabilirim!";
            if (name.isEmpty()) return "⌚ Henüz bağlı bir akıllı saat yok. 'Akıllı saatimi bağla' dersen Bluetooth taramasını hemen başlatabilirim!";
            return "⌚ Akıllı Saatin: " + name + "\n"
                    + "• Durum: " + (conn ? "🟢 Bağlı" : "🟠 Eşleşmiş (bağlantı bekleniyor)") + "\n"
                    + (bat >= 0 ? ("• Pil: %" + bat + "\n") : "")
                    + "• Plan Bildirim Köprüsü: " + (enabled ? "Açık" : "Kapalı");
        } catch (Exception e) {
            return "⚠️ Saat durumu alınamadı: " + e.getMessage();
        }
    }

    private static boolean isEmailTrackMissionIntent(String low) {
        if (low == null || !mentionsEmailIntent(low)) return false;
        return low.contains("takip") || low.contains("gorev") || low.contains("gelince")
                || low.contains("geldiginde") || low.contains("gelirse") || low.contains("bildir")
                || low.contains("haber ver");
    }

    private static JSONObject inferEmailActionFromTurkish(String msg) {
        try {
            String low = foldTr(msg);
            if (!mentionsEmailIntent(low)) return null;

            // Email tracking mission ("Trendyol'dan mail gelince bildir", "önemli e-postaları takip et", "e-posta takibi görevi ekle")
            if (isEmailTrackMissionIntent(low) && !isDeleteOrClearVerb(low)) {
                String q = cleanEmailQuery(msg)
                        .replaceAll("(?i)\\b(takip\\s*et|takibi|takip|g[öo]rev\\w*|olarak|gelince|geldi[ğg]inde|gelirse|bildir\\w*|haber\\s*ver\\w*|hat[ıi]rlat\\w*|ekle\\w*|ba[şs]lat\\w*|ver\\w*)\\b", " ")
                        .replaceAll("\\s+", " ").trim();
                boolean wantsImp = low.contains("onemli") || low.contains("acil");
                boolean autoPlan = low.contains("hatirlatma ekle") || low.contains("plan ekle");
                String effQ = !q.isEmpty() ? q : (wantsImp ? "important" : "all");
                return new JSONObject()
                        .put("type", "TRACK_EMAIL")
                        .put("query", effQ)
                        .put("autoCreatePlan", autoPlan)
                        .put("autoDeleteAfterMin", extractAutoDeleteAfterMinutes(msg));
            }

            if (isDeleteOrClearVerb(low) && (low.contains("gorev") || low.contains("takip"))) {
                return null; // Let mission delete guard handle removing an email tracking mission!
            }

            if (low.contains("sil") || low.contains("cop") || low.contains("kaldir")) {
                String q = cleanEmailQuery(msg);
                return new JSONObject().put("type", "DELETE_EMAIL").put("query", q.isEmpty() ? "son" : q);
            }
            if (low.contains("okundu") || low.contains("okunmadi")) {
                boolean seen = !low.contains("okunmadi") || low.contains("okunmamis");
                if (low.contains("okunmadi yap") || low.contains("okunmadi isaretle")) seen = false;
                boolean all = low.contains("tum") || low.contains("hepsi") || low.contains("butun");
                String q = all ? "all" : cleanEmailQuery(msg);
                return new JSONObject().put("type", "MARK_EMAIL_READ").put("query", q.isEmpty() ? "all" : q).put("seen", seen);
            }
            if (low.contains("oku") || low.contains("ne yaziyor") || low.contains("icerig") || low.contains("detay")
                    || low.contains("cevir") || low.contains("ac ") || low.endsWith(" ac")) {
                boolean wantsPlan = low.contains("hatirlat") || low.contains("plan") || low.contains("alarm") || low.contains("ekle");
                String q = cleanEmailQuery(msg);
                return new JSONObject().put("type", "READ_EMAIL").put("query", q.isEmpty() ? "son" : q).put("extractPlan", wantsPlan);
            }
            String q = cleanEmailQuery(msg);
            boolean wantsUnread = low.contains("okunmamis") || low.contains("yeni");
            boolean wantsImportant = low.contains("onemli") || low.contains("acil");
            boolean wantsToday = low.contains("bugun");
            if (!q.isEmpty() && !q.equals("son") && !q.equals("ilk")) {
                return new JSONObject().put("type", "SEARCH_EMAILS").put("query", q);
            }
            String filter = wantsUnread ? "unread" : (wantsImportant ? "important" : (wantsToday ? "today" : "all"));
            return new JSONObject().put("type", "CHECK_EMAILS").put("filter", filter).put("refresh", true);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static JSONObject inferFollowUpTimeEdit(String msg, JSONArray plansList, JSONArray history) {
        try {
            if (history == null || history.length() == 0) return null;
            String prevAi = "";
            for (int i = history.length() - 1; i >= 0; i--) {
                JSONObject h = history.optJSONObject(i);
                if (h != null && !"user".equals(h.optString("role"))) {
                    prevAi = h.optString("text", "");
                    break;
                }
            }
            String pLow = foldTr(prevAi);
            boolean prevAskedTime = pLow.contains("saat kac") || pLow.contains("yeni saat") || pLow.contains("hangi saat")
                    || pLow.contains("saati kac") || pLow.contains("saatini kac") || pLow.contains("kaca al") || pLow.contains("kac yapayim");
            if (!prevAskedTime) return null;

            String low = foldTr(msg).trim();
            if (isDeleteOrClearVerb(low) || mentionsEmailIntent(low) || low.length() > 48) return null;

            List<String> times = extractTurkishTimes(msg, Calendar.getInstance());
            if (times.isEmpty()) {
                // Accept bare hour answer like "18" or "8" or "akşam 8"
                String norm = normalizeSpokenTurkishNumbersForTime(low);
                Matcher mb = Pattern.compile("^\\s*(?:saat\\s+)?([01]?\\d|2[0-3])(?:\\s*[:.\\s]\\s*([0-5]\\d))?\\s*(?:olsun|yap|yapalim)?\\s*$").matcher(norm);
                if (mb.find()) {
                    int h = adjustHourForTurkishPeriod(Integer.parseInt(mb.group(1)), detectTurkishDayPeriod(norm));
                    int m = mb.group(2) != null ? Integer.parseInt(mb.group(2)) : 0;
                    times.add(String.format(Locale.ROOT, "%02d:%02d", h, m));
                }
            }
            if (times.isEmpty()) return null;

            JSONObject act = new JSONObject().put("type", "EDIT_PLAN");
            JSONObject matchedPrev = findExistingPlanInMessage(prevAi, plansList, "");
            if (matchedPrev != null) {
                act.put("scope", "match");
                act.put("target", matchedPrev.optString("id", matchedPrev.optString("title", "")));
            } else {
                act.put("scope", "last_added");
                act.put("target", "");
            }
            JSONArray ts = new JSONArray();
            for (String t : times) ts.put(t);
            act.put("times", ts);
            return act;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static JSONArray enforceMissedIntentActions(Context ctx, String msg, JSONArray actions, boolean usedNativeGoogleSearch, boolean online, JSONArray plansList, JSONArray history, JSONObject appCtx) {
        String low = foldTr(msg);
        try {
            // CRITICAL GUARD 0: Personal Memory & Live X (Twitter) — NEVER confuse with reminders, generic news agenda, or plan deletion!
            JSONObject memOrX = inferMemoryOrXCommand(ctx, msg, low, history);
            if (memOrX != null) {
                String mt = memOrX.optString("type", "");
                JSONArray cleaned = new JSONArray();
                for (int i = 0; i < actions.length(); i++) {
                    JSONObject a = actions.optJSONObject(i);
                    if (a == null) continue;
                    String t = a.optString("type", "").toUpperCase(Locale.ROOT);
                    if ("SAVE_MEMORY".equals(mt) || "QUERY_MEMORY".equals(mt) || "DELETE_MEMORY".equals(mt)) {
                        if ("ADD_PLAN".equals(t) || "DELETE_PLAN".equals(t) || "CLEAR_PLANS".equals(t)
                                || "EDIT_PLAN".equals(t) || "WEB_SEARCH".equals(t) || "OPEN_COMPOSER".equals(t)) continue;
                    }
                    if ("GET_X_TRENDS".equals(mt) || "CHECK_X_ACCOUNT".equals(mt) || "TRACK_X".equals(mt)) {
                        if ("ADD_PLAN".equals(t) || "GET_AGENDA".equals(t) || "TRACK_AGENDA".equals(t)
                                || "WEB_SEARCH".equals(t) || "TRACK_TOPIC".equals(t) || "OPEN_COMPOSER".equals(t)) continue;
                    }
                    cleaned.put(a);
                }
                actions = cleaned;
                if (!hasActionType(actions, mt)) {
                    actions.put(memOrX);
                }
                // For pure memory or X actions, return immediately so plan/agenda/delete guards never hijack them!
                if ("SAVE_MEMORY".equals(mt) || "QUERY_MEMORY".equals(mt) || "DELETE_MEMORY".equals(mt)
                        || "GET_X_TRENDS".equals(mt) || "CHECK_X_ACCOUNT".equals(mt) || "TRACK_X".equals(mt)) {
                    return actions;
                }
            }

            if (mentionsEmailIntent(low)
                    && !hasActionType(actions, "CHECK_EMAILS", "SEARCH_EMAILS", "READ_EMAIL", "MARK_EMAIL_READ", "DELETE_EMAIL", "TRACK_EMAIL", "REMOVE_MISSION")) {
                JSONObject emAct = inferEmailActionFromTurkish(msg);
                if (emAct != null) {
                    // Remove mistaken WEB_SEARCH or DELETE_PLAN if user was actually asking about email
                    JSONArray cleaned = new JSONArray();
                    for (int i = 0; i < actions.length(); i++) {
                        JSONObject a = actions.optJSONObject(i);
                        if (a == null) continue;
                        String t = a.optString("type", "").toUpperCase(Locale.ROOT);
                        if ("WEB_SEARCH".equals(t) || "SYNC_EMAILS".equals(t) || "TRACK_TOPIC".equals(t)) continue;
                        if ("DELETE_EMAIL".equals(emAct.optString("type")) && ("DELETE_PLAN".equals(t) || "CLEAR_PLANS".equals(t) || "REMOVE_MISSION".equals(t))) continue;
                        cleaned.put(a);
                    }
                    cleaned.put(emAct);
                    actions = cleaned;
                }
            }

            // CRITICAL GUARD 1: Mission deletion ("az önce eklediğin görevi sil", "Beşiktaş görevini kaldır") -> NEVER touch reminders!
            boolean isDeleteIntent = isDeleteOrClearVerb(low);
            if (isDeleteIntent && !mentionsEmailIntent(low) && isMissionOnlyDelete(low)) {
                JSONArray cleaned = new JSONArray();
                for (int i = 0; i < actions.length(); i++) {
                    JSONObject a = actions.optJSONObject(i);
                    if (a == null) continue;
                    String t = a.optString("type", "").toUpperCase(Locale.ROOT);
                    if ("DELETE_PLAN".equals(t) || "CLEAR_PLANS".equals(t) || "ADD_PLAN".equals(t)
                            || "WEB_SEARCH".equals(t) || "TRACK_TEAM".equals(t) || "TRACK_YOUTUBE".equals(t)) {
                        continue;
                    }
                    if ("REMOVE_MISSION".equals(t)) {
                        String qf = foldTr(a.optString("query", "")).trim();
                        if (qf.isEmpty() || isContextualPlanRef(qf) || isContextualPlanRef(low)) {
                            a.put("scope", "latest");
                            a.put("query", "");
                        }
                    }
                    cleaned.put(a);
                }
                actions = cleaned;
                if (!hasActionType(actions, "REMOVE_MISSION")) {
                    JSONObject mDel = inferMissionDeleteAction(msg);
                    if (mDel != null) actions.put(mDel);
                }
            }

            // CRITICAL GUARD 2: Plan deletion (including explicit date delete "6 ocaktaki bütün hatırlatmaları sil") & NEVER hallucinate ADD_PLAN!
            // NOTE: Sub-field deletes ("notunu sil", "alarmı kapat/kaldır", "tekrarı kaldır") are handled as EDIT_PLAN in Guard 2b, NOT whole-plan deletion!
            boolean subFieldDelete = isSubFieldDelete(low);
            if (isDeleteIntent && !subFieldDelete && !mentionsEmailIntent(low) && !isMissionOnlyDelete(low) && !M11LifeCommands.isLifeDeleteOrClear(low)) {
                boolean explicitlyAlsoAdds = low.contains("yerine") || low.contains("ekle") || low.contains("olustur");
                Calendar msgDateCal = Calendar.getInstance();
                boolean msgHasDate = !isContextualPlanRef(low) && extractTurkishExplicitDate(msg, msgDateCal);
                String msgRemainingTarget = cleanPlanDeleteTarget(msg);

                JSONArray cleaned = new JSONArray();
                for (int i = 0; i < actions.length(); i++) {
                    JSONObject a = actions.optJSONObject(i);
                    if (a == null) continue;
                    String t = a.optString("type", "").toUpperCase(Locale.ROOT);
                    if (!explicitlyAlsoAdds && ("ADD_PLAN".equals(t) || "WEB_SEARCH".equals(t) || "TRACK_TEAM".equals(t))) {
                        continue;
                    }
                    // Upgrade generic DELETE_PLAN(target="all"/"6 ocak"/"az önce eklediğimiz") into proper CLEAR_PLANS or last_added
                    if ("DELETE_PLAN".equals(t)) {
                        String trg = foldTr(a.optString("target", a.optString("query", ""))).trim();
                        if (trg.equals("all") || trg.equals("hepsi") || trg.equals("tumu") || trg.equals("tum") || trg.equals("butun") || trg.equals("*")) {
                            cleaned.put(new JSONObject().put("type", "CLEAR_PLANS").put("scope", "all"));
                            continue;
                        }
                        if (trg.equals("done") || trg.equals("biten") || trg.equals("tamamlanan")) {
                            cleaned.put(new JSONObject().put("type", "CLEAR_PLANS").put("scope", "done"));
                            continue;
                        }
                        if (trg.equals("today") || trg.equals("bugun")) {
                            cleaned.put(new JSONObject().put("type", "CLEAR_PLANS").put("scope", "today"));
                            continue;
                        }
                        if (msgHasDate && msgRemainingTarget.isEmpty()) {
                            cleaned.put(new JSONObject().put("type", "CLEAR_PLANS").put("scope", "date").put("date", fmtDate(msgDateCal)));
                            continue;
                        }
                        if (trg.isEmpty() || isContextualPlanRef(trg) || isContextualPlanRef(low)) {
                            a.put("scope", "last_added");
                            a.put("target", "");
                        }
                    }
                    cleaned.put(a);
                }
                actions = cleaned;
                if (!hasActionType(actions, "DELETE_PLAN", "CLEAR_PLANS", "REMOVE_MISSION", "CLEAR_NOTIFICATIONS", "EMPTY_TRASH")) {
                    JSONObject ctxFirst = inferContextualAppAction(msg, plansList);
                    if (ctxFirst != null && ("CLEAR_NOTIFICATIONS".equals(ctxFirst.optString("type")) || "EMPTY_TRASH".equals(ctxFirst.optString("type")))) {
                        actions.put(ctxFirst);
                    } else {
                        JSONObject delAct = inferPlanDeleteAction(msg);
                        if (delAct != null) actions.put(delAct);
                    }
                }
            }

            // CRITICAL GUARD 2b: Existing reminder editing ("Melih hatırlatmasını akşam 8 yap", "saati 18 değiştir", "Melih'in adını Ahmet yap", "6 Ocak'taki hatırlatmayı 10 Ocak'a al", "not ekle", "her gün yap", "alarmını kapat")
            if (!hasActionType(actions, "EDIT_PLAN", "RESCHEDULE_PLAN", "DELETE_PLAN", "CLEAR_PLANS")) {
                JSONObject followUpEdit = inferFollowUpTimeEdit(msg, plansList, history);
                if (followUpEdit != null) {
                    JSONArray cleaned = new JSONArray();
                    cleaned.put(followUpEdit);
                    actions = cleaned;
                }
            }
            if (isPlanEditIntent(msg, low, plansList) && !hasActionType(actions, "DELETE_PLAN", "CLEAR_PLANS", "REMOVE_MISSION", "CHANGE_THEME", "SET_APP_PREF", "CHECK_UPDATE", "UNDO_DELETE")) {
                if (hasActionType(actions, "EDIT_PLAN", "RESCHEDULE_PLAN")) {
                    // Strip any mistaken duplicate ADD_PLAN / WEB_SEARCH / OPEN_COMPOSER when editing an existing reminder!
                    boolean alsoWantsNew = low.contains("ve yeni") || low.contains("bir de yeni");
                    if (!alsoWantsNew) {
                        JSONArray cleaned = new JSONArray();
                        for (int i = 0; i < actions.length(); i++) {
                            JSONObject a = actions.optJSONObject(i);
                            if (a == null) continue;
                            String at = a.optString("type", "").toUpperCase(Locale.ROOT);
                            if ("ADD_PLAN".equals(at) || "WEB_SEARCH".equals(at) || "OPEN_COMPOSER".equals(at)) continue;
                            cleaned.put(a);
                        }
                        actions = cleaned;
                    }
                } else {
                    JSONObject editAct = inferPlanEditAction(msg, plansList);
                    if (editAct != null) {
                        JSONArray cleaned = new JSONArray();
                        for (int i = 0; i < actions.length(); i++) {
                            JSONObject a = actions.optJSONObject(i);
                            if (a == null) continue;
                            String at = a.optString("type", "").toUpperCase(Locale.ROOT);
                            if ("ADD_PLAN".equals(at) || "WEB_SEARCH".equals(at) || "OPEN_COMPOSER".equals(at) || "NAVIGATE_TAB".equals(at)) continue;
                            if (subFieldDelete && ("DELETE_PLAN".equals(at) || "CLEAR_PLANS".equals(at))) continue;
                            cleaned.put(a);
                        }
                        cleaned.put(editAct);
                        actions = cleaned;
                    }
                }
            }

            // Contextual & full-app action guard (undo, snooze/edit last added, watch, notifications, prefs, update, backup)
            if (actions.length() == 0) {
                JSONObject ctxAct = inferContextualAppAction(msg, plansList);
                if (ctxAct != null) actions.put(ctxAct);
            }

            if (!mentionsXPlatform(low) && (low.contains("gundem") || low.contains("son dakika") || low.contains("bugun ne oldu") || low.contains("haberlerde ne var"))
                    && !hasActionType(actions, "GET_AGENDA", "TRACK_AGENDA", "GET_X_TRENDS")) {
                boolean wantsTrack = low.contains("takip") || low.contains("bildir") || low.contains("haber ver");
                actions.put(new JSONObject()
                        .put("type", wantsTrack ? "TRACK_AGENDA" : "GET_AGENDA")
                        .put("query", detectAgendaCategory(msg)));
            }
            if (!isDeleteIntent && (low.contains("youtube") || low.contains("kanal"))
                    && (low.contains("takip") || low.contains("bildir") || low.contains("hatirlat") || low.contains("hatirlar") || low.contains("haber") || low.contains("video"))
                    && !hasActionType(actions, "TRACK_YOUTUBE", "REMOVE_MISSION")) {
                String ch = cleanYouTubeQuery(msg);
                String chLow = foldTr(ch);
                if (chLow.isEmpty() || chLow.equals("benim") || chLow.equals("kanalim") || chLow.equals("kanalimi")) {
                    String savedYt = M11TrackerStore.getMemoryValue(ctx, "youtube_channel");
                    if (!savedYt.isEmpty()) ch = savedYt;
                }
                if (!ch.isEmpty()) {
                    actions.put(new JSONObject().put("type", "TRACK_YOUTUBE").put("query", ch));
                }
            }
            if (!isDeleteIntent && (low.contains("mac") || low.contains("fikstur")) && !low.contains("gundem")
                    && !hasActionType(actions, "TRACK_TEAM", "EDIT_PLAN", "RESCHEDULE_PLAN", "REMOVE_MISSION", "DELETE_PLAN", "CLEAR_PLANS")) {
                String tm = extractTeamFromTurkish(msg);
                String tmLow = foldTr(tm);
                if (tmLow.isEmpty() || tmLow.equals("benim") || tmLow.equals("takimim") || tmLow.equals("tuttugum") || tmLow.equals("tuttugum takim")) {
                    String savedTeam = M11TrackerStore.getMemoryValue(ctx, "favorite_team");
                    if (!savedTeam.isEmpty()) tm = savedTeam;
                }
                if (!tm.isEmpty()) {
                    actions.put(new JSONObject()
                            .put("type", "TRACK_TEAM")
                            .put("query", tm)
                            .put("competitionFilter", detectCompetitionFilter(msg))
                            .put("minutesBefore", extractMinutesBeforeFromTurkish(msg))
                            .put("autoDeleteAfterMin", extractAutoDeleteAfterMinutes(msg)));
                }
            }

            // CRITICAL GUARD 2d: Reminder listing/telling ("hatırlatmaları bana söyle", "hatırlatmalarımı oku", "6 Ocak'taki hatırlatmaları söyle") -> NEVER add a reminder!
            if (isReminderListOrQueryIntent(low)) {
                JSONArray cleaned = new JSONArray();
                for (int i = 0; i < actions.length(); i++) {
                    JSONObject a = actions.optJSONObject(i);
                    if (a == null) continue;
                    String at = a.optString("type", "").toUpperCase(Locale.ROOT);
                    if ("ADD_PLAN".equals(at) || "WEB_SEARCH".equals(at) || "OPEN_COMPOSER".equals(at)) continue;
                    cleaned.put(a);
                }
                actions = cleaned;
                if (!hasActionType(actions, "SEARCH_PLANS", "DAILY_BRIEFING", "PLAN_STATS", "LIST_TRASH", "LIST_MISSIONS")) {
                    JSONObject listCmd = inferNewUtilityCommand(msg, low, plansList);
                    if (listCmd != null) actions.put(listCmd);
                }
            }

            // NEW V41 SAFE COMMANDS (checked cleanly without colliding with existing add/edit/delete/email/mission guards!)
            if (!isDeleteIntent && !hasActionType(actions, "ADD_PLAN", "EDIT_PLAN", "RESCHEDULE_PLAN", "DELETE_PLAN", "CLEAR_PLANS",
                    "TRACK_TEAM", "TRACK_EMAIL", "TRACK_YOUTUBE", "TRACK_AGENDA", "GET_AGENDA", "TRACK_TOPIC",
                    "CHECK_EMAILS", "SEARCH_EMAILS", "READ_EMAIL", "MARK_EMAIL_READ", "DELETE_EMAIL", "REMOVE_MISSION")) {
                JSONObject newCmd = inferNewUtilityCommand(msg, low, plansList);
                if (newCmd != null) {
                    String nt = newCmd.optString("type", "");
                    if (!hasActionType(actions, nt)) {
                        JSONArray cleaned = new JSONArray();
                        for (int i = 0; i < actions.length(); i++) {
                            JSONObject a = actions.optJSONObject(i);
                            if (a != null && !"WEB_SEARCH".equalsIgnoreCase(a.optString("type"))) cleaned.put(a);
                        }
                        cleaned.put(newCmd);
                        actions = cleaned;
                    }
                }
            }

            // NEW V45 EVERYDAY LIFE COMMANDS (115+ practical commands — isolated cleanly AFTER all core guards!)
            boolean explicitAddReminder = low.contains("hatirlatma ekle") || low.contains("hatirlatma kur") || low.contains("hatirlatma olustur");
            if (!explicitAddReminder && !hasActionType(actions, "EDIT_PLAN", "RESCHEDULE_PLAN", "DELETE_PLAN", "CLEAR_PLANS",
                    "TRACK_TEAM", "TRACK_EMAIL", "TRACK_YOUTUBE", "TRACK_AGENDA", "GET_AGENDA", "TRACK_TOPIC",
                    "CHECK_EMAILS", "SEARCH_EMAILS", "READ_EMAIL", "MARK_EMAIL_READ", "DELETE_EMAIL", "REMOVE_MISSION",
                    "DUPLICATE_PLAN", "MOVE_OVERDUE", "LIST_TRASH", "DAILY_BRIEFING", "SEARCH_PLANS", "PLAN_STATS",
                    "QUICK_TIMER", "LIVE_WEATHER", "LIVE_FINANCE", "QUICK_UTILITY", "SHOW_COMMANDS_HELP",
                    "SAVE_MEMORY", "QUERY_MEMORY", "DELETE_MEMORY", "GET_X_TRENDS", "CHECK_X_ACCOUNT", "TRACK_X")) {
                JSONObject lifeAct = M11LifeCommands.tryMatchAndExecute(ctx, msg, low, plansList, appCtx);
                if (lifeAct != null) {
                    JSONArray cleaned = new JSONArray();
                    cleaned.put(lifeAct);
                    actions = cleaned;
                }
            }

            // CRITICAL GUARD 3: ADD_PLAN reliability net — even if user omitted time, date, or title (e.g. "hatırlatma ekle", "Melih hatırlatma ekle"), ALWAYS add immediately!
            if (isReminderAddIntent(msg, low)
                    && !hasActionType(actions, "ADD_PLAN", "LIFE_CMD", "TRACK_TEAM", "TRACK_EMAIL", "TRACK_YOUTUBE", "TRACK_TOPIC", "TRACK_AGENDA",
                    "GET_AGENDA", "EDIT_PLAN", "RESCHEDULE_PLAN", "COMPLETE_PLAN", "DELETE_PLAN", "CLEAR_PLANS",
                    "DUPLICATE_PLAN", "MOVE_OVERDUE", "LIST_TRASH", "DAILY_BRIEFING", "SEARCH_PLANS", "PLAN_STATS",
                    "QUICK_TIMER", "LIVE_WEATHER", "LIVE_FINANCE", "QUICK_UTILITY", "SHOW_COMMANDS_HELP",
                    "UNDO_DELETE", "JUMP_DATE", "CHANGE_THEME", "SET_APP_PREF", "CHECK_WATCH_STATUS",
                    "CHECK_NOTIFICATIONS", "CONNECT_WATCH", "TOGGLE_MISSION", "SYNC_MISSIONS", "LIST_MISSIONS",
                    "REMOVE_MISSION", "CHECK_UPDATE", "EXPORT_BACKUP")) {
                JSONObject rescued = parseTurkishDirectReminder(msg, true);
                if (rescued != null) {
                    rescued.put("type", "ADD_PLAN");
                    // Strip mistaken OPEN_COMPOSER / WEB_SEARCH / NAVIGATE_TAB when LLM got confused by missing time/details!
                    JSONArray cleaned = new JSONArray();
                    for (int i = 0; i < actions.length(); i++) {
                        JSONObject a = actions.optJSONObject(i);
                        if (a == null) continue;
                        String at = a.optString("type", "").toUpperCase(Locale.ROOT);
                        if ("WEB_SEARCH".equals(at) || "OPEN_COMPOSER".equals(at) || "NAVIGATE_TAB".equals(at)) continue;
                        cleaned.put(a);
                    }
                    cleaned.put(rescued);
                    actions = cleaned;
                }
            }
            // If running without native Google Search and user asks a current factual/date/price question -> auto web search!
            if (online && !usedNativeGoogleSearch && actions.length() == 0 && !mentionsEmailIntent(low) && !isDeleteIntent) {
                if (low.contains("ne zaman") || low.contains("kac tl") || low.contains("hava durumu")
                        || low.contains("sinav tarihi") || low.contains("cikis tarihi") || low.contains("yeni bolum")) {
                    actions.put(new JSONObject().put("type", "WEB_SEARCH").put("query", msg));
                }
            }
        } catch (Exception ignored) {}
        return actions;
    }

    // ==================== TOOL 0: FULL IN-APP EMAIL INTELLIGENCE & CONTROL ====================
    private static JSONArray loadEmailsForM11(Context ctx, boolean forceRefresh, boolean[] didRefreshOut) {
        try {
            int accCnt = StandaloneImapClient.getAccountCount(ctx);
            if (accCnt <= 0) return new JSONArray();
            boolean online = OtaUpdateManager.isOnline(ctx);
            JSONArray cached = new JSONArray(StandaloneImapClient.getCachedEmailsJson(ctx));
            if (online && (forceRefresh || cached.length() == 0)) {
                String syncJson = StandaloneImapClient.syncAllAccounts(ctx, false, "inbox", 50);
                JSONObject sj = new JSONObject(syncJson);
                JSONArray fresh = sj.optJSONArray("emails");
                if (didRefreshOut != null && didRefreshOut.length > 0) didRefreshOut[0] = true;
                if (fresh != null && fresh.length() > 0) return fresh;
                return new JSONArray(StandaloneImapClient.getCachedEmailsJson(ctx));
            }
            return cached;
        } catch (Exception ignored) {
            return new JSONArray();
        }
    }

    private static JSONObject toCompactMailCard(JSONObject m) {
        JSONObject c = new JSONObject();
        try {
            c.put("accountId", m.optString("accountId", ""));
            c.put("accountEmail", m.optString("accountEmail", ""));
            c.put("accountLabel", m.optString("accountLabel", "E-Posta"));
            c.put("accountColor", m.optString("accountColor", "#ff6a00"));
            c.put("folder", m.optString("folder", "INBOX"));
            c.put("uid", m.optString("uid", ""));
            c.put("from", m.optString("from", ""));
            c.put("fromName", m.optString("fromName", "Gönderen"));
            c.put("subject", m.optString("subject", "(Konusuz)"));
            c.put("dateText", m.optString("dateText", ""));
            c.put("unread", m.optBoolean("unread", false));
        } catch (Exception ignored) {}
        return c;
    }

    private static boolean isImportantEmail(JSONObject m) {
        String hay = foldTr(m.optString("fromName", "") + " " + m.optString("from", "") + " " + m.optString("subject", ""));
        String[] kws = {
                "fatura", "odeme", "banka", "ekstre", "kart", "kargo", "teslimat", "siparis",
                "dogrulama", "kod", "guvenlik", "sifre", "randevu", "sinav", "bilet", "ucus",
                "acil", "uyari", "vergi", "okul", "universite", "invoice", "receipt", "payment",
                "verify", "verification", "security", "alert", "code", "order", "delivery", "bank"
        };
        for (String k : kws) {
            if (hay.contains(k)) return true;
        }
        return false;
    }

    private static List<JSONObject> findMatchingEmails(JSONArray emails, String rawQuery, boolean preferUnread, int maxCount) {
        List<JSONObject> out = new ArrayList<>();
        if (emails == null || emails.length() == 0) return out;
        String q = foldTr(rawQuery != null ? rawQuery : "").trim();

        // Direct ordinal / latest shortcuts ("son", "ilk", "1", "2", "ikinci", etc.)
        int directIdx = -1;
        if (q.isEmpty() || q.equals("son") || q.equals("en son") || q.equals("ilk") || q.equals("1") || q.equals("birinci")) {
            directIdx = 0;
        } else if (q.equals("2") || q.equals("ikinci")) {
            directIdx = 1;
        } else if (q.equals("3") || q.equals("ucuncu")) {
            directIdx = 2;
        } else if (q.matches("^\\d{1,2}$")) {
            directIdx = Math.max(0, Integer.parseInt(q) - 1);
        }

        if (directIdx >= 0) {
            if (preferUnread) {
                int seen = 0;
                for (int i = 0; i < emails.length(); i++) {
                    JSONObject m = emails.optJSONObject(i);
                    if (m != null && m.optBoolean("unread", false)) {
                        if (seen == directIdx) { out.add(m); return out; }
                        seen++;
                    }
                }
            }
            if (directIdx < emails.length() && emails.optJSONObject(directIdx) != null) {
                out.add(emails.optJSONObject(directIdx));
            }
            return out;
        }

        String[] tokens = q.split("\\s+");
        List<JSONObject> scored = new ArrayList<>();
        List<Integer> scores = new ArrayList<>();
        for (int i = 0; i < emails.length(); i++) {
            JSONObject m = emails.optJSONObject(i);
            if (m == null) continue;
            String fromF = foldTr(m.optString("fromName", "") + " " + m.optString("from", ""));
            String subjF = foldTr(m.optString("subject", ""));
            String accF = foldTr(m.optString("accountLabel", "") + " " + m.optString("accountEmail", ""));
            String allF = fromF + " " + subjF + " " + accF;

            int sc = 0;
            if (allF.contains(q)) sc += 30;
            int matchedToks = 0;
            for (String tk : tokens) {
                if (tk.length() < 2) continue;
                if (fromF.contains(tk)) { sc += 12; matchedToks++; }
                else if (subjF.contains(tk)) { sc += 10; matchedToks++; }
                else if (accF.contains(tk)) { sc += 5; matchedToks++; }
            }
            if (sc > 0 && matchedToks > 0) {
                if (preferUnread && m.optBoolean("unread", false)) sc += 6;
                scored.add(m);
                scores.add(sc);
            }
        }

        // Pick top maxCount by highest score (newest-first preserved on ties)
        boolean[] used = new boolean[scored.size()];
        for (int k = 0; k < Math.min(maxCount, scored.size()); k++) {
            int bestI = -1;
            int bestS = -1;
            for (int i = 0; i < scored.size(); i++) {
                if (!used[i] && scores.get(i) > bestS) {
                    bestS = scores.get(i);
                    bestI = i;
                }
            }
            if (bestI >= 0) {
                used[bestI] = true;
                out.add(scored.get(bestI));
            }
        }
        return out;
    }

    private static JSONObject executeCheckEmails(Context ctx, String originalMsg, String rawFilter, boolean refresh) {
        JSONObject out = new JSONObject();
        JSONArray cards = new JSONArray();
        try {
            if (StandaloneImapClient.getAccountCount(ctx) == 0) {
                out.put("ok", true);
                out.put("summary", "📧 Henüz bağlı bir e-posta hesabın yok. Alt menüdeki E-Posta sekmesinden Google (Gmail) veya başka bir hesabını bağladığında tüm maillerini buradan kontrol edip özetleyebilirim!");
                out.put("mailItems", cards);
                out.put("emailsChanged", false);
                return out;
            }
            boolean[] refreshed = new boolean[]{false};
            JSONArray emails = loadEmailsForM11(ctx, refresh, refreshed);
            String filter = rawFilter != null ? rawFilter.toLowerCase(Locale.ROOT).trim() : "all";

            Calendar startOfToday = Calendar.getInstance();
            startOfToday.set(Calendar.HOUR_OF_DAY, 0);
            startOfToday.set(Calendar.MINUTE, 0);
            startOfToday.set(Calendar.SECOND, 0);
            startOfToday.set(Calendar.MILLISECOND, 0);
            long todayStartMs = startOfToday.getTimeInMillis();

            int totalUnread = 0;
            List<JSONObject> selected = new ArrayList<>();
            for (int i = 0; i < emails.length(); i++) {
                JSONObject m = emails.optJSONObject(i);
                if (m == null) continue;
                boolean unread = m.optBoolean("unread", false);
                if (unread) totalUnread++;
                boolean keep = true;
                if ("unread".equals(filter)) keep = unread;
                else if ("important".equals(filter)) keep = isImportantEmail(m);
                else if ("today".equals(filter)) keep = m.optLong("sortTs", 0L) >= todayStartMs;
                if (keep && selected.size() < 12) selected.add(m);
            }

            if (selected.isEmpty()) {
                String emptyMsg = "unread".equals(filter)
                        ? "📧 Harika! Şu an okunmamış yeni e-postan yok (toplam " + emails.length() + " mail güncel)."
                        : ("important".equals(filter)
                        ? "📧 Son e-postalarında acil veya önemli (fatura/banka/kargo/kod) bir ileti görünmüyor."
                        : ("today".equals(filter)
                        ? "📧 Bugün gelen yeni bir e-posta görünmüyor."
                        : "📧 Gelen kutun şu an boş görünüyor."));
                out.put("ok", true);
                out.put("summary", emptyMsg);
                out.put("mailItems", cards);
                out.put("emailsChanged", refreshed[0]);
                return out;
            }

            StringBuilder listing = new StringBuilder();
            for (int i = 0; i < selected.size(); i++) {
                JSONObject m = selected.get(i);
                if (i < 5) cards.put(toCompactMailCard(m));
                listing.append(i + 1).append(". [")
                        .append(m.optBoolean("unread") ? "OKUNMADI" : "OKUNDU").append("] ")
                        .append(m.optString("fromName", "Gönderen")).append(" — ")
                        .append(m.optString("subject", "(Konusuz)"))
                        .append(" (").append(m.optString("dateText", "")).append(")\n");
            }

            String summary;
            if (OtaUpdateManager.isOnline(ctx)) {
                String sys = "Sen Meleven M11 e-posta asistanısın. Kullanıcının gerçek gelen kutusundaki "
                        + "e-postaları (toplam " + emails.length() + " mail, " + totalUnread + " okunmamış) analiz et.\n"
                        + "Önemli olanları öne çıkararak kısa, net, doğal ve sesli okunmaya da uygun Türkçe özet ver (İngilizce konu başlıklarını Türkçeye çevirerek anlat).\n"
                        + "İstersen sonunda hangi maili okumamı veya okundu yapmamı istediğini 1 kısa cümleyle hatırlat.\n"
                        + "SADECE JSON döndür: {\"reply\":\"📧 ...\"}\n\nE-POSTALAR:\n" + listing;
                JSONObject parsed = parseLlmJson(callBestAvailableLlm(ctx, sys, originalMsg));
                summary = (parsed != null && !parsed.optString("reply", "").trim().isEmpty())
                        ? parsed.optString("reply").trim()
                        : buildDeterministicMailListText(selected, totalUnread, filter);
            } else {
                summary = "📵 Çevrimdışı (önbellekteki maillerin):\n\n" + buildDeterministicMailListText(selected, totalUnread, filter);
            }

            out.put("ok", true);
            out.put("summary", summary);
            out.put("mailItems", cards);
            out.put("emailsChanged", refreshed[0]);
        } catch (Exception e) {
            try {
                out.put("ok", false);
                out.put("summary", "⚠️ E-postalar kontrol edilirken hata oldu: " + e.getMessage());
                out.put("mailItems", cards);
            } catch (Exception ignored) {}
        }
        return out;
    }

    private static String buildDeterministicMailListText(List<JSONObject> list, int totalUnread, String filter) {
        StringBuilder sb = new StringBuilder();
        sb.append("📧 Gelen Kutun (").append(totalUnread).append(" okunmamış):\n\n");
        for (int i = 0; i < Math.min(6, list.size()); i++) {
            JSONObject m = list.get(i);
            sb.append(m.optBoolean("unread") ? "• 🟠 " : "• ")
                    .append(m.optString("fromName", "Gönderen")).append(": ")
                    .append(m.optString("subject", "(Konusuz)"))
                    .append(" (").append(m.optString("dateText", "")).append(")\n");
        }
        return sb.toString().trim();
    }

    private static JSONObject executeSearchEmails(Context ctx, String originalMsg, String query) {
        JSONObject out = new JSONObject();
        JSONArray cards = new JSONArray();
        try {
            if (StandaloneImapClient.getAccountCount(ctx) == 0) {
                out.put("ok", true);
                out.put("summary", "📧 Arama yapmak için önce E-Posta sekmesinden hesabını bağlamalısın.");
                out.put("mailItems", cards);
                return out;
            }
            boolean[] refreshed = new boolean[]{false};
            String lowMsg = foldTr(originalMsg);
            boolean forceRefresh = lowMsg.contains("yeni") || lowMsg.contains("simdi") || lowMsg.contains("kontrol") || lowMsg.contains("kod");
            JSONArray emails = loadEmailsForM11(ctx, forceRefresh, refreshed);
            List<JSONObject> matches = findMatchingEmails(emails, query, false, 6);

            if (matches.isEmpty()) {
                out.put("ok", true);
                out.put("summary", "📧 \"" + query + "\" ile eşleşen bir e-posta bulunamadı (son " + emails.length() + " e-posta tarandı).");
                out.put("mailItems", cards);
                out.put("emailsChanged", refreshed[0]);
                return out;
            }

            // If user asks for content/code/amount/status inside a matched mail, fetch #1 body automatically!
            boolean wantsDetail = matches.size() == 1
                    || lowMsg.contains("kod") || lowMsg.contains("sifre") || lowMsg.contains("tutar")
                    || lowMsg.contains("ne yaziyor") || lowMsg.contains("durum") || lowMsg.contains("ne zaman")
                    || lowMsg.contains("oku") || lowMsg.contains("hatirlat");
            if (wantsDetail && OtaUpdateManager.isOnline(ctx)) {
                return summarizeSingleEmailWithBody(ctx, originalMsg, matches.get(0),
                        lowMsg.contains("hatirlat") || lowMsg.contains("plan") || lowMsg.contains("ekle"),
                        refreshed[0], matches);
            }

            StringBuilder sb = new StringBuilder("📧 \"").append(query).append("\" için ").append(matches.size()).append(" e-posta buldum:\n\n");
            for (int i = 0; i < matches.size(); i++) {
                JSONObject m = matches.get(i);
                if (i < 5) cards.put(toCompactMailCard(m));
                sb.append(i + 1).append(". ").append(m.optBoolean("unread") ? "🟠 " : "")
                        .append(m.optString("fromName")).append(" — ")
                        .append(m.optString("subject"))
                        .append(" (").append(m.optString("dateText")).append(")\n");
            }
            sb.append("\nİçeriğini okumamı istediğin mailin üzerine dokunabilir veya bana söyleyebilirsin.");

            out.put("ok", true);
            out.put("summary", sb.toString().trim());
            out.put("mailItems", cards);
            out.put("emailsChanged", refreshed[0]);
        } catch (Exception e) {
            try {
                out.put("ok", false);
                out.put("summary", "⚠️ E-posta aramasında hata oldu: " + e.getMessage());
                out.put("mailItems", cards);
            } catch (Exception ignored) {}
        }
        return out;
    }

    private static JSONObject executeReadEmail(Context ctx, String originalMsg, String query, boolean extractPlan) {
        JSONObject out = new JSONObject();
        JSONArray cards = new JSONArray();
        try {
            if (StandaloneImapClient.getAccountCount(ctx) == 0) {
                out.put("ok", true);
                out.put("summary", "📧 Önce E-Posta sekmesinden bir hesap bağlamalısın.");
                out.put("mailItems", cards);
                return out;
            }
            boolean[] refreshed = new boolean[]{false};
            boolean preferUnread = foldTr(originalMsg).contains("okunmamis") || foldTr(originalMsg).contains("yeni");
            JSONArray emails = loadEmailsForM11(ctx, preferUnread, refreshed);
            List<JSONObject> matches = findMatchingEmails(emails, query, preferUnread, 3);
            if (matches.isEmpty() && emails.length() > 0) {
                matches.add(emails.getJSONObject(0));
            }
            if (matches.isEmpty()) {
                out.put("ok", true);
                out.put("summary", "📧 Okunacak bir e-posta bulunamadı.");
                out.put("mailItems", cards);
                return out;
            }
            return summarizeSingleEmailWithBody(ctx, originalMsg, matches.get(0), extractPlan, refreshed[0], matches);
        } catch (Exception e) {
            try {
                out.put("ok", false);
                out.put("summary", "⚠️ E-posta okunamadı: " + e.getMessage());
                out.put("mailItems", cards);
            } catch (Exception ignored) {}
        }
        return out;
    }

    private static JSONObject summarizeSingleEmailWithBody(Context ctx, String originalMsg, JSONObject mail, boolean extractPlan, boolean refreshed, List<JSONObject> extraMatches) {
        JSONObject out = new JSONObject();
        JSONArray cards = new JSONArray();
        try {
            cards.put(toCompactMailCard(mail));
            if (extraMatches != null) {
                for (int i = 1; i < Math.min(3, extraMatches.size()); i++) {
                    cards.put(toCompactMailCard(extraMatches.get(i)));
                }
            }
            String from = mail.optString("fromName", mail.optString("from", "Gönderen"));
            String subj = mail.optString("subject", "(Konusuz)");
            String dateTxt = mail.optString("dateText", "");

            if (!OtaUpdateManager.isOnline(ctx)) {
                out.put("ok", true);
                out.put("summary", "📵 Çevrimdışı modda tam mail içeriği indirilemiyor.\n📧 " + from + " — " + subj + " (" + dateTxt + ")");
                out.put("mailItems", cards);
                out.put("emailsChanged", refreshed);
                return out;
            }

            String bodyResp = StandaloneImapClient.fetchEmailBody(
                    ctx, mail.optString("accountId"), mail.optString("uid"), mail.optString("folder", "INBOX"));
            JSONObject bj = new JSONObject(bodyResp);
            if (!bj.optBoolean("ok", false)) {
                out.put("ok", false);
                out.put("summary", "⚠️ E-posta içeriği indirilemedi: " + bj.optString("error", "Hata"));
                out.put("mailItems", cards);
                return out;
            }
            String rawBody = bj.optString("body", "").trim();
            String clipped = rawBody.length() > 3800 ? rawBody.substring(0, 3800) + "..." : rawBody;

            Calendar now = Calendar.getInstance();
            String sys = "Sen Meleven M11 e-posta asistanısın. Bugün: " + fmtDate(now) + " saat " + fmtHm(now) + ".\n"
                    + "Aşağıdaki e-postayı akıcı, anlaşılır TÜRKÇE ile özetle (eğer e-posta İngilizce veya başka dildeyse doğrudan Türkçeye çevirip özetle).\n"
                    + "Varsa doğrulama kodu, tutar, son ödeme tarihi, kargo durumu veya yapılması gereken adımı mutlaka netçe vurgula.\n"
                    + (extractPlan
                    ? "Kullanıcı bu mailden hatırlatma/plan eklemeni istiyor — mailde tarih/saat varsa plansToAdd dizisine ekle!\n"
                    : "Kullanıcı hatırlatma istemediyse plansToAdd=[] bırak.\n")
                    + "SADECE JSON döndür: {\"reply\":\"📧 ...\",\"plansToAdd\":[{\"title\":\"...\",\"note\":\"...\",\"date\":\"YYYY-MM-DD\",\"times\":[\"HH:MM\"],\"repeat\":\"once\",\"cat\":\"personal\"}]}\n\n"
                    + "GÖNDEREN: " + from + "\nKONU: " + subj + "\nTARİH: " + dateTxt + "\nİÇERİK:\n" + clipped;

            JSONObject parsed = parseLlmJson(callBestAvailableLlm(ctx, sys, originalMsg));
            String summary;
            JSONArray plansToAdd = new JSONArray();
            if (parsed != null && !parsed.optString("reply", "").trim().isEmpty()) {
                summary = parsed.optString("reply").trim();
                plansToAdd = sanitizePlansArray(parsed.optJSONArray("plansToAdd"));
            } else {
                String excerpt = clipped.length() > 550 ? clipped.substring(0, 550) + "..." : clipped;
                summary = "📧 " + from + " — " + subj + " (" + dateTxt + ")\n\n" + excerpt;
            }

            out.put("ok", true);
            out.put("summary", summary);
            out.put("mailItems", cards);
            out.put("plansToAdd", plansToAdd);
            out.put("emailsChanged", refreshed);
        } catch (Exception e) {
            try {
                out.put("ok", false);
                out.put("summary", "⚠️ E-posta özetlenemedi: " + e.getMessage());
                out.put("mailItems", cards);
            } catch (Exception ignored) {}
        }
        return out;
    }

    private static JSONObject executeMarkEmailRead(Context ctx, String query, boolean seen) {
        JSONObject out = new JSONObject();
        try {
            if (!OtaUpdateManager.isOnline(ctx)) {
                out.put("ok", false);
                out.put("summary", "📵 E-posta okundu durumunu güncellemek için internet gerekir.");
                return out;
            }
            JSONArray emails = new JSONArray(StandaloneImapClient.getCachedEmailsJson(ctx));
            String q = foldTr(query != null ? query : "").trim();
            List<JSONObject> targets = new ArrayList<>();
            if (q.isEmpty() || q.equals("all") || q.equals("hepsi") || q.equals("tumu") || q.equals("okunmamis")) {
                for (int i = 0; i < emails.length() && targets.size() < 15; i++) {
                    JSONObject m = emails.optJSONObject(i);
                    if (m != null && (seen ? m.optBoolean("unread", false) : !m.optBoolean("unread", false))) {
                        targets.add(m);
                    }
                }
            } else {
                targets = findMatchingEmails(emails, query, seen, 5);
            }

            if (targets.isEmpty()) {
                out.put("ok", true);
                out.put("summary", seen ? "📧 Okunmamış eşleşen e-posta bulunamadı." : "📧 Eşleşen e-posta bulunamadı.");
                out.put("emailsChanged", false);
                return out;
            }

            int updated = 0;
            for (JSONObject m : targets) {
                String r = StandaloneImapClient.setEmailSeen(ctx, m.optString("accountId"), m.optString("uid"), m.optString("folder", "INBOX"), seen);
                if (new JSONObject(r).optBoolean("ok", false)) updated++;
            }
            out.put("ok", true);
            out.put("emailsChanged", updated > 0);
            if (updated == 1) {
                JSONObject m = targets.get(0);
                out.put("summary", (seen ? "✅ Okundu işaretlendi: " : "🟠 Okunmadı yapıldı: ") + m.optString("fromName") + " — " + m.optString("subject"));
            } else {
                out.put("summary", (seen ? "✅ " : "🟠 ") + updated + " e-posta " + (seen ? "okundu" : "okunmadı") + " olarak işaretlendi!");
            }
        } catch (Exception e) {
            try {
                out.put("ok", false);
                out.put("summary", "⚠️ Okundu durumu güncellenemedi: " + e.getMessage());
            } catch (Exception ignored) {}
        }
        return out;
    }

    private static JSONObject executeDeleteEmail(Context ctx, String query) {
        JSONObject out = new JSONObject();
        try {
            if (!OtaUpdateManager.isOnline(ctx)) {
                out.put("ok", false);
                out.put("summary", "📵 E-posta silmek için internet bağlantısı gerekir.");
                return out;
            }
            String q = foldTr(query != null ? query : "").trim();
            if (q.equals("all") || q.equals("hepsi") || q.equals("tumu")) {
                out.put("ok", false);
                out.put("summary", "⚠️ Güvenlik için tüm gelen kutunu tek seferde silmiyorum — silmek istediğin gönderenin veya konunun adını söyleyebilirsin.");
                return out;
            }
            JSONArray emails = new JSONArray(StandaloneImapClient.getCachedEmailsJson(ctx));
            int cap = (q.isEmpty() || q.equals("son") || q.equals("ilk")) ? 1 : 3;
            List<JSONObject> targets = findMatchingEmails(emails, query, false, cap);
            if (targets.isEmpty()) {
                out.put("ok", false);
                out.put("summary", "📧 \"" + query + "\" ile eşleşen silinecek e-posta bulunamadı.");
                return out;
            }
            int deleted = 0;
            StringBuilder names = new StringBuilder();
            for (JSONObject m : targets) {
                String r = StandaloneImapClient.deleteEmail(ctx, m.optString("accountId"), m.optString("uid"), m.optString("folder", "INBOX"));
                if (new JSONObject(r).optBoolean("ok", false)) {
                    deleted++;
                    names.append("• ").append(m.optString("fromName")).append(" — ").append(m.optString("subject")).append("\n");
                }
            }
            out.put("ok", deleted > 0);
            out.put("emailsChanged", deleted > 0);
            out.put("summary", deleted > 0
                    ? ("🗑️ " + deleted + " e-posta silindi:\n" + names.toString().trim())
                    : "⚠️ E-posta sunucudan silinemedi.");
        } catch (Exception e) {
            try {
                out.put("ok", false);
                out.put("summary", "⚠️ E-posta silinirken hata oldu: " + e.getMessage());
            } catch (Exception ignored) {}
        }
        return out;
    }

    private static void appendMailItems(JSONArray dst, JSONArray src) {
        if (dst == null || src == null) return;
        for (int i = 0; i < src.length() && dst.length() < 6; i++) {
            JSONObject o = src.optJSONObject(i);
            if (o != null) dst.put(o);
        }
    }

    private static String cleanEmailQuery(String raw) {
        if (raw == null) return "";
        String s = raw.replaceAll("(?i)(e[-\\s]?post[a]?lar[ıi]?m[ıi]?z?[da]*|e[-\\s]?post[a]?lar[ıi]?|e[-\\s]?post[a]?m[ıi]?|e[-\\s]?posta|maillerim[ıi]?[da]*|maillerin[ıi]?|mailleri|mailim[ıi]?|mailin[ıi]?|maili|mailler|mail|gmail|gelen\\s*kutusunu|gelen\\s*kutumu|gelen\\s*kutusu|kontrol\\s*et|kontrol\\s*edebileyim|kontrol|okunmamış|okunmamis|okundu\\s*yap|okundu\\s*işaretle|okunmadı\\s*yap|okundu|okunmadı|okunmadi|özetle|ozetle|oku|içeriğini|icerigini|içinde\\s*ne\\s*yazıyor|ne\\s*yazıyor|türkçeye\\s*çevir|çevir|cevir|sil|kaldır|kaldir|bana|benim|bak|var\\s*mı|var\\s*mi|gelen|yeni|önemli|onemli|tüm|tum|hepsini|hepsi|bütün|butun|ara|bul|göster|goster|lütfen|lutfen|ac|aç|bugün|bugun)", "")
                .replaceAll("['’](dan|den|tan|ten|in|ın|un|ün|nın|nin|da|de)", "")
                .replaceAll("[?!.,]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return s;
    }

    // ==================== TOOL 0B: AUTONOMOUS EMAIL TRACKING MISSION ====================
    private static List<JSONObject> filterEmailsForTracker(JSONArray emails, String filterMode, String query) {
        List<JSONObject> out = new ArrayList<>();
        if (emails == null || emails.length() == 0) return out;
        if ("all".equals(filterMode)) {
            for (int i = 0; i < Math.min(20, emails.length()); i++) {
                JSONObject m = emails.optJSONObject(i);
                if (m != null) out.add(m);
            }
            return out;
        }
        if ("important".equals(filterMode)) {
            for (int i = 0; i < emails.length() && out.size() < 20; i++) {
                JSONObject m = emails.optJSONObject(i);
                if (m != null && isImportantEmail(m)) out.add(m);
            }
            return out;
        }
        return findMatchingEmails(emails, query, false, 20);
    }

    public static JSONObject executeTrackEmail(Context ctx, String rawQuery, boolean autoCreatePlan, int autoDeleteAfterMin) {
        JSONObject res = new JSONObject();
        try {
            if (StandaloneImapClient.getAccountCount(ctx) <= 0) {
                res.put("ok", false);
                res.put("summary", "📧 E-posta takibi görevi başlatmak için önce alt menüdeki E-Posta sekmesinden Gmail veya başka bir e-posta hesabını bağlamalısın!");
                return res;
            }
            String q = rawQuery != null ? rawQuery.trim() : "";
            String qf = foldTr(q);
            String filterMode;
            String displayName;
            if (qf.isEmpty() || qf.equals("all") || qf.equals("hepsi") || qf.equals("tumu") || qf.equals("tum") || qf.equals("yeni") || qf.equals("her mail")) {
                filterMode = "all";
                displayName = "Tüm Yeni E-Postalar";
                q = "all";
            } else if (qf.equals("important") || qf.equals("onemli") || qf.equals("acil")) {
                filterMode = "important";
                displayName = "Önemli E-Postalar (Fatura/Banka/Kargo/Kod)";
                q = "important";
            } else {
                filterMode = "query";
                displayName = "E-Posta: " + capitalizeTr(q);
            }

            boolean[] didRefresh = new boolean[]{false};
            JSONArray emails = loadEmailsForM11(ctx, true, didRefresh);
            List<JSONObject> existing = filterEmailsForTracker(emails, filterMode, q);
            JSONArray seenIds = new JSONArray();
            String latestTitle = "Yeni eşleşen e-posta bekleniyor";
            String latestKey = "";
            for (int i = 0; i < Math.min(30, existing.size()); i++) {
                JSONObject m = existing.get(i);
                String k = m.optString("accountId", "") + ":" + m.optString("uid", "");
                if (!k.equals(":")) seenIds.put(k);
                if (i == 0) {
                    latestKey = k;
                    latestTitle = m.optString("fromName", "Gönderen") + " — " + m.optString("subject", "(Konusuz)");
                }
            }

            JSONObject tracker = new JSONObject();
            tracker.put("type", "email");
            tracker.put("name", displayName);
            tracker.put("query", q);
            tracker.put("filterMode", filterMode);
            tracker.put("externalId", "email_" + filterMode + "_" + Math.abs(qf.hashCode()));
            tracker.put("autoCreatePlan", autoCreatePlan);
            tracker.put("autoDeleteAfterMin", autoDeleteAfterMin);
            tracker.put("enabled", true);
            String noteTxt = autoCreatePlan
                    ? "Yeni eşleşen e-posta gelince anında bildirir + hatırlatma oluşturur"
                    : "Yeni eşleşen e-posta gelince telefon + akıllı saate anında bildirir";
            if (autoDeleteAfterMin >= 0) noteTxt += " · " + formatAutoDeleteTr(autoDeleteAfterMin);
            tracker.put("note", noteTxt);
            tracker.put("lastSeenId", latestKey);
            tracker.put("seenIds", seenIds);
            tracker.put("lastTitle", latestTitle);
            tracker.put("lastCheckedMs", System.currentTimeMillis());
            M11TrackerStore.upsertTracker(ctx, tracker);
            M11TrackerStore.appendMissionLog(ctx, "📧", displayName + " görevi eklendi", existing.size() + " mevcut mail tarandı");

            StringBuilder sb = new StringBuilder();
            sb.append("📧 ").append(displayName).append(" takibi M11 Görevler'e eklendi!\n");
            sb.append("🎯 Yeni eşleşen bir e-posta geldiğinde telefonuna ve akıllı saatine anında bildirim düşecek");
            if (autoCreatePlan) sb.append(" ve otomatik hatırlatma oluşturulacak");
            sb.append(".\n");
            if (!existing.isEmpty()) {
                sb.append("\nSon eşleşen mailler (").append(existing.size()).append("):\n");
                for (int i = 0; i < Math.min(3, existing.size()); i++) {
                    JSONObject m = existing.get(i);
                    sb.append("• ").append(m.optString("fromName", "Gönderen")).append(" — ")
                            .append(m.optString("subject", "(Konusuz)")).append("\n");
                }
            }

            res.put("ok", true);
            res.put("emailsChanged", didRefresh[0]);
            res.put("summary", sb.toString().trim());
        } catch (Exception e) {
            try {
                res.put("ok", false);
                res.put("summary", "⚠️ E-posta takip görevi eklenemedi: " + e.getMessage());
            } catch (Exception ignored) {}
        }
        return res;
    }

    // ==================== TOOL 1: LIVE SPORTS TEAM FIXTURES (ALL COMPETITIONS, EXACT TIMES, TBD AUTO-SYNC) ====================
    public static JSONObject executeTrackTeam(Context ctx, String rawTeamQuery, int minutesBefore) {
        return executeTrackTeam(ctx, rawTeamQuery, minutesBefore, detectCompetitionFilter(rawTeamQuery), -1);
    }

    public static JSONObject executeTrackTeam(Context ctx, String rawTeamQuery, int minutesBefore, String competitionFilter, int autoDeleteAfterMin) {
        JSONObject res = new JSONObject();
        try {
            String searchName = normalizeTeamSearchQuery(rawTeamQuery);
            String searchUrl = "https://site.web.api.espn.com/apis/common/v3/search?query="
                    + URLEncoder.encode(searchName, "UTF-8") + "&limit=6&type=team";
            JSONObject sj = new JSONObject(httpGet(searchUrl, 10000));
            JSONArray items = sj.optJSONArray("items");
            JSONObject chosen = null;

            if (items != null && items.length() > 0) {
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
            String effFilter = (competitionFilter != null && !competitionFilter.trim().isEmpty()) ? competitionFilter.trim().toLowerCase(Locale.ROOT) : "all";
            int safeMinsBefore = Math.max(0, Math.min(180, minutesBefore));

            JSONArray fixtures = fetchUpcomingFixtures(sport, league, teamId, effFilter);
            JSONArray plans = new JSONArray();
            JSONArray addedKeys = new JSONArray();
            JSONArray tbdKeys = new JSONArray();
            long nowMs = System.currentTimeMillis();

            StringBuilder lines = new StringBuilder();
            int limit = Math.min(40, fixtures.length());
            int tbdCount = 0;
            for (int i = 0; i < limit; i++) {
                JSONObject fx = fixtures.optJSONObject(i);
                if (fx == null) continue;
                long kickoffMs = fx.optLong("kickoffMs", 0L);
                if (kickoffMs <= nowMs) continue;

                boolean timeValid = fx.optBoolean("timeValid", true);
                String lgName = fx.optString("leagueName", "").trim();
                String matchTitle = fx.optString("title", teamName + " Maçı");
                String fxId = fx.optString("id", String.valueOf(kickoffMs));
                String srcKey = "m11_match_" + teamId + "_" + fxId;

                Calendar calKick = Calendar.getInstance();
                calKick.setTimeInMillis(kickoffMs);

                JSONObject plan = new JSONObject();
                plan.put("sourceKey", srcKey);
                plan.put("updateExisting", true);
                plan.put("title", ("basketball".equalsIgnoreCase(sport) ? "🏀 " : "⚽ ") + matchTitle);
                plan.put("repeat", "once");
                plan.put("cat", "urgent");
                plan.put("sendToWatch", true);
                if (autoDeleteAfterMin >= 0) {
                    plan.put("autoDelete", true);
                    plan.put("autoDeleteAfterMin", autoDeleteAfterMin);
                }

                if (timeValid) {
                    long remindMs = kickoffMs - (safeMinsBefore * 60_000L);
                    if (remindMs <= nowMs + 60_000L) remindMs = kickoffMs;
                    Calendar calRem = Calendar.getInstance();
                    calRem.setTimeInMillis(remindMs);
                    String dateIso = fmtDate(calRem);
                    String remHm = fmtHm(calRem);
                    String kickHm = fmtHm(calKick);

                    StringBuilder noteSb = new StringBuilder();
                    if (!lgName.isEmpty()) noteSb.append("🏆 ").append(lgName).append(" · ");
                    noteSb.append("Maç saati: ").append(kickHm);
                    if (safeMinsBefore > 0) noteSb.append(" (").append(safeMinsBefore).append(" dk önce alarm)");
                    if (autoDeleteAfterMin >= 0) noteSb.append(" · ").append(formatAutoDeleteTr(autoDeleteAfterMin));
                    plan.put("note", noteSb.toString());
                    plan.put("date", dateIso);
                    plan.put("times", new JSONArray().put(remHm));

                    if (i < 12) {
                        lines.append("• ").append(fmtPrettyDate(calKick)).append(" ").append(kickHm)
                                .append(" — ").append(matchTitle)
                                .append(!lgName.isEmpty() ? (" (" + lgName + ")") : "").append("\n");
                    }
                } else {
                    tbdCount++;
                    tbdKeys.put(srcKey);
                    String dateIso = fmtDate(calKick);
                    StringBuilder noteSb = new StringBuilder();
                    if (!lgName.isEmpty()) noteSb.append("🏆 ").append(lgName).append(" · ");
                    noteSb.append("Saat henüz açıklanmadı — açıklanınca M11 otomatik güncelleyecek");
                    if (autoDeleteAfterMin >= 0) noteSb.append(" · ").append(formatAutoDeleteTr(autoDeleteAfterMin));
                    plan.put("note", noteSb.toString());
                    plan.put("date", dateIso);
                    plan.put("times", new JSONArray()); // NEVER fabricate 23:00 for unannounced kickoff times!

                    if (i < 12) {
                        lines.append("• ").append(fmtPrettyDate(calKick)).append(" (Saat açıklanacak)")
                                .append(" — ").append(matchTitle)
                                .append(!lgName.isEmpty() ? (" (" + lgName + ")") : "").append("\n");
                    }
                }

                plans.put(plan);
                addedKeys.put(srcKey);
            }

            String filterLbl = competitionFilterLabel(effFilter);
            String trackerName = "all".equals(effFilter) ? teamName : (teamName + " · " + filterLbl);
            String trackerExtId = teamId + "_" + effFilter;

            JSONObject tracker = new JSONObject();
            tracker.put("type", "team");
            tracker.put("name", trackerName);
            tracker.put("query", rawTeamQuery);
            tracker.put("externalId", trackerExtId);
            tracker.put("teamId", teamId);
            tracker.put("sport", sport);
            tracker.put("league", league);
            tracker.put("competitionFilter", effFilter);
            tracker.put("minutesBefore", safeMinsBefore);
            tracker.put("autoDeleteAfterMin", autoDeleteAfterMin);
            tracker.put("enabled", true);
            String trkNote = filterLbl + " · " + (safeMinsBefore > 0 ? ("Maçtan " + safeMinsBefore + " dk önce alarm") : "Tam açıklanan maç saatinde alarm");
            if (autoDeleteAfterMin >= 0) trkNote += " · " + formatAutoDeleteTr(autoDeleteAfterMin);
            tracker.put("note", trkNote);
            tracker.put("addedKeys", addedKeys);
            tracker.put("tbdKeys", tbdKeys);
            tracker.put("lastCheckedMs", System.currentTimeMillis());
            tracker.put("lastTitle", plans.length() > 0 ? plans.getJSONObject(0).optString("title") : "Yeni fikstür bekleniyor");
            M11TrackerStore.upsertTracker(ctx, tracker);
            M11TrackerStore.appendMissionLog(ctx, "⚽", trackerName + " görevi eklendi", plans.length() + " yaklaşan maç planlandı");

            String summary;
            if (plans.length() > 0) {
                summary = "⚽ " + trackerName + " canlı fikstürü çekildi ve belli olan " + plans.length()
                        + " yaklaşan maç planlarına eklendi (" + filterLbl
                        + (safeMinsBefore > 0 ? (", maçtan " + safeMinsBefore + " dk önce") : ", tam açıklanan saatlerde")
                        + (autoDeleteAfterMin >= 0 ? (", " + formatAutoDeleteTr(autoDeleteAfterMin)) : "") + "):\n\n"
                        + lines.toString().trim()
                        + (plans.length() > 12 ? ("\n... ve +" + (plans.length() - 12) + " ileri tarihli maç daha!") : "")
                        + (tbdCount > 0 ? ("\n\nℹ️ " + tbdCount + " maçın saati henüz federasyon tarafından açıklanmadığı için saatsiz eklendi — açıklandığı an M11 otomatik güncelleyecek.") : "")
                        + "\n\n🎯 Görevler sekmesine eklendi!";
            } else {
                summary = "🎯 " + trackerName + " Görevler sekmesine eklendi! \"" + filterLbl + "\" kapsamında şu an yaklaşan maç görünmüyor; açıklandığında M11 otomatik planlayacak.";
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
        return fetchUpcomingFixtures(sport, league, teamId, "all");
    }

    public static JSONArray fetchUpcomingFixtures(String sport, String league, String teamId, String competitionFilter) {
        JSONArray out = new JSONArray();
        try {
            JSONArray evs = null;
            if ("soccer".equalsIgnoreCase(sport)) {
                // Query ALL competitions at once (Super Lig + UEFA Champions/Europa/Conference + Cups + Friendlies)!
                try {
                    String allUrl = "https://site.api.espn.com/apis/site/v2/sports/soccer/all/teams/" + teamId + "/schedule?fixture=true";
                    JSONObject jAll = new JSONObject(httpGet(allUrl, 12000));
                    evs = jAll.optJSONArray("events");
                } catch (Exception ignored) {}
            }
            if (evs == null || evs.length() == 0) {
                String base = "https://site.api.espn.com/apis/site/v2/sports/" + sport + "/" + league + "/teams/" + teamId + "/schedule";
                String raw = "soccer".equalsIgnoreCase(sport) ? httpGet(base + "?fixture=true", 10000) : httpGet(base, 10000);
                JSONObject j = new JSONObject(raw);
                evs = j.optJSONArray("events");
                if ((evs == null || evs.length() == 0) && "soccer".equalsIgnoreCase(sport)) {
                    j = new JSONObject(httpGet(base, 10000));
                    evs = j.optJSONArray("events");
                }
            }
            if (evs == null) return out;

            long now = System.currentTimeMillis();
            Set<String> seenIds = new HashSet<>();
            for (int i = 0; i < evs.length(); i++) {
                JSONObject ev = evs.optJSONObject(i);
                if (ev == null) continue;
                long ms = parseIsoUtcMillis(ev.optString("date", ""));
                if (ms <= now) continue;

                String evId = ev.optString("id", String.valueOf(ms));
                if (!seenIds.add(evId)) continue;

                JSONObject lgObj = ev.optJSONObject("league");
                String lgName = lgObj != null ? lgObj.optString("name", "") : "";
                String lgSlug = lgObj != null ? lgObj.optString("slug", "") : "";
                if (!matchesCompetitionFilter(lgName, lgSlug, competitionFilter)) continue;

                boolean timeValid = ev.optBoolean("timeValid", true);
                JSONArray comps = ev.optJSONArray("competitions");
                if (comps != null && comps.length() > 0) {
                    JSONObject c0 = comps.optJSONObject(0);
                    if (c0 != null) {
                        if (!c0.optBoolean("timeValid", true)) timeValid = false;
                        JSONObject st = c0.optJSONObject("status");
                        JSONObject stType = st != null ? st.optJSONObject("type") : null;
                        if (stType != null) {
                            String sd = stType.optString("shortDetail", "").trim();
                            String dt = stType.optString("detail", "").trim();
                            if ("TBD".equalsIgnoreCase(sd) || "TBD".equalsIgnoreCase(dt) || sd.toUpperCase(Locale.ROOT).contains("TBD")) {
                                timeValid = false;
                            }
                        }
                    }
                }

                String name = ev.optString("name", "").replace(" at ", " - ").replace(" vs ", " - ");
                JSONObject fx = new JSONObject();
                fx.put("id", evId);
                fx.put("title", name);
                fx.put("kickoffMs", ms);
                fx.put("timeValid", timeValid);
                fx.put("leagueName", lgName);
                fx.put("leagueSlug", lgSlug);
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

    // ==================== TOOL 4: FULL LIVE WEB SEARCH & UNIVERSAL EVENT TRACKING ====================
    public static JSONObject executeTrackTopic(Context ctx, String query, boolean saveTracker) {
        return executeTrackTopic(ctx, query, saveTracker, -1, query);
    }

    public static JSONObject executeTrackTopic(Context ctx, String query, boolean saveTracker, int autoDeleteAfterMin, String originalMsg) {
        JSONObject res = new JSONObject();
        try {
            String cleanQuery = stripAutoDeletePhrase(query);
            if (cleanQuery.isEmpty()) cleanQuery = query.trim();
            JSONArray news = fetchGoogleNewsTr(cleanQuery, 5);
            JSONArray web = fetchDuckDuckGoWeb(cleanQuery, 6);
            String latestKey = news.length() > 0
                    ? news.getJSONObject(0).optString("title", "")
                    : (web.length() > 0 ? web.getJSONObject(0).optString("title", "") : "");

            if (saveTracker) {
                JSONObject tracker = new JSONObject();
                tracker.put("type", "topic");
                tracker.put("name", cleanQuery);
                tracker.put("query", cleanQuery);
                tracker.put("externalId", "topic_" + Math.abs(cleanQuery.toLowerCase(Locale.ROOT).hashCode()));
                tracker.put("autoDeleteAfterMin", autoDeleteAfterMin);
                tracker.put("enabled", true);
                String tNote = "Web ve haberlerde yeni gelişme/takvim oldukça bildirir";
                if (autoDeleteAfterMin >= 0) tNote += " · " + formatAutoDeleteTr(autoDeleteAfterMin);
                tracker.put("note", tNote);
                tracker.put("lastSeenId", latestKey);
                tracker.put("lastTitle", latestKey);
                tracker.put("lastCheckedMs", System.currentTimeMillis());
                M11TrackerStore.upsertTracker(ctx, tracker);
                M11TrackerStore.appendMissionLog(ctx, "🌐", "\"" + cleanQuery + "\" web görevi eklendi", latestKey);
            }

            // Universal schedule extraction: for ANY non-football event (F1, exams, concerts, TV series, games, etc.),
            // extract ALL known upcoming dates with their EXACT announced times & attach autoDeleteAfterMin!
            JSONArray extractedPlans = new JSONArray();
            if (OtaUpdateManager.isOnline(ctx) && (web.length() > 0 || news.length() > 0)) {
                StringBuilder ev = new StringBuilder();
                for (int i = 0; i < web.length(); i++) {
                    JSONObject w = web.optJSONObject(i);
                    ev.append("- [WEB] ").append(w.optString("title")).append(": ").append(w.optString("snippet")).append("\n");
                }
                for (int i = 0; i < news.length(); i++) {
                    JSONObject n = news.optJSONObject(i);
                    ev.append("- [HABER] ").append(n.optString("title")).append("\n");
                }
                Calendar now = Calendar.getInstance();
                String sys = "Sen M11 evrensel takvim & etkinlik çıkarıcısısın. Bugün: " + fmtDate(now) + " saat " + fmtHm(now) + ".\n"
                        + "Aşağıdaki GERÇEK CANLI WEB SONUÇLARINDAN \"" + cleanQuery + "\" ile ilgili BELLİ OLAN gelecek tarihli TÜM etkinlik/bölüm/sınav/yarış/konser/çıkış tarihlerini çıkar.\n"
                        + "KURALLAR:\n"
                        + "1. SADECE bugünden sonraki ve sonuçlarda net tarihi geçen etkinlikleri ekle (uydurma tarih EKLEME!).\n"
                        + "2. Saati sonuçlarda açıkça belirtilmişse TAM açıklanan saati `times:[\"HH:MM\"]` yaz. Saat açıklanmamışsa ASLA saat uydurma (23:00 veya 09:00 koyma) — `times:[]` bırak!\n"
                        + "3. Kullanıcı kapsam/filtre belirttiyse ('sadece ...') yalnızca o kapsama uyanları al.\n"
                        + "SADECE JSON döndür: {\"plansToAdd\":[{\"title\":\"...\",\"note\":\"...\",\"date\":\"YYYY-MM-DD\",\"times\":[],\"repeat\":\"once\",\"cat\":\"personal\"}]}\n\n"
                        + "CANLI SONUÇLAR:\n" + ev;
                JSONObject parsed = parseLlmJson(callBestAvailableLlm(ctx, sys, originalMsg != null ? originalMsg : cleanQuery));
                if (parsed != null && parsed.optJSONArray("plansToAdd") != null) {
                    JSONArray rawP = parsed.optJSONArray("plansToAdd");
                    String todayIso = fmtDate(now);
                    for (int i = 0; i < rawP.length(); i++) {
                        JSONObject p = rawP.optJSONObject(i);
                        if (p == null) continue;
                        String d = normalizeIsoDateOrFallback(optCleanStr(p, "date"), "");
                        if (d.isEmpty() || d.compareTo(todayIso) < 0) continue;
                        String t = optCleanStr(p, "title");
                        if (t.isEmpty()) continue;
                        JSONObject cp = new JSONObject();
                        cp.put("sourceKey", "m11_evt_" + Math.abs((cleanQuery + "_" + d + "_" + t).toLowerCase(Locale.ROOT).hashCode()));
                        cp.put("title", t);
                        String nt = optCleanStr(p, "note");
                        if (autoDeleteAfterMin >= 0) nt = (nt.isEmpty() ? "" : nt + " · ") + formatAutoDeleteTr(autoDeleteAfterMin);
                        cp.put("note", nt);
                        cp.put("date", d);
                        JSONArray ts = p.optJSONArray("times");
                        JSONArray validTs = new JSONArray();
                        if (ts != null) {
                            for (int k = 0; k < ts.length(); k++) {
                                String hm = ts.optString(k, "").trim().replace('.', ':');
                                if (hm.matches("^([01]?\\d|2[0-3]):[0-5]\\d$")) validTs.put(hm);
                            }
                        }
                        cp.put("times", validTs);
                        cp.put("repeat", "once");
                        cp.put("cat", optCleanStr(p, "cat").isEmpty() ? "personal" : optCleanStr(p, "cat"));
                        cp.put("sendToWatch", true);
                        if (autoDeleteAfterMin >= 0) {
                            cp.put("autoDelete", true);
                            cp.put("autoDeleteAfterMin", autoDeleteAfterMin);
                        }
                        extractedPlans.put(cp);
                    }
                }
            }

            JSONArray links = new JSONArray();
            StringBuilder sb = new StringBuilder();
            if (saveTracker) {
                sb.append("🎯 \"").append(cleanQuery).append("\" Görevler sekmesine eklendi!");
                if (autoDeleteAfterMin >= 0) sb.append(" (").append(formatAutoDeleteTr(autoDeleteAfterMin)).append(")");
                sb.append("\n");
            }
            if (extractedPlans.length() > 0) {
                sb.append("📅 Belli olan ").append(extractedPlans.length()).append(" yaklaşan tarih planlarına eklendi:\n");
                for (int i = 0; i < Math.min(8, extractedPlans.length()); i++) {
                    JSONObject ep = extractedPlans.getJSONObject(i);
                    JSONArray ets = ep.optJSONArray("times");
                    String etm = (ets != null && ets.length() > 0) ? (" " + ets.optString(0)) : " (Saatsiz)";
                    sb.append("• ").append(ep.optString("date")).append(etm).append(" — ").append(ep.optString("title")).append("\n");
                }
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
            } else if (extractedPlans.length() == 0) {
                sb.append("Şu an yeni sonuç görünmüyor — gelişme düştüğünde anında bildireceğim.");
            }
            res.put("ok", true);
            res.put("plans", extractedPlans);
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

    private static JSONObject executeFullWebSearchWithSynthesis(Context ctx, String originalUserMsg, String query, int autoDeleteAfterMin) {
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
                    + "Kullanıcı hatırlatma/plan eklemeni istediyse ve web sonuçlarında net gelecek tarih(ler) varsa HEPSİNİ plansToAdd içine ekle. Saat açıkça yazıyorsa TAM açıklanan saati koy; saat belli değilse times:[] bırak (ASLA saat uydurma!). Kullanıcı hatırlatma istemediyse plansToAdd=[] bırak.\n"
                    + "SADECE JSON döndür: {\"reply\":\"...\",\"plansToAdd\":[{\"title\":\"...\",\"note\":\"...\",\"date\":\"YYYY-MM-DD\",\"times\":[],\"repeat\":\"once\",\"cat\":\"personal\"}]}\n\n"
                    + "CANLI WEB SONUÇLARI:\n" + evidence;

            String raw = callBestAvailableLlm(ctx, synthSys, originalUserMsg);
            JSONObject parsed = parseLlmJson(raw);
            if (parsed != null && !parsed.optString("reply", "").trim().isEmpty()) {
                out.put("summary", parsed.optString("reply").trim());
                JSONArray pArr = sanitizePlansArray(parsed.optJSONArray("plansToAdd"), originalUserMsg);
                if (autoDeleteAfterMin >= 0) {
                    for (int i = 0; i < pArr.length(); i++) {
                        JSONObject po = pArr.optJSONObject(i);
                        if (po != null) {
                            po.put("autoDelete", true);
                            po.put("autoDeleteAfterMin", autoDeleteAfterMin);
                        }
                    }
                }
                out.put("plansToAdd", pArr);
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
            JSONArray cachedSyncEmails = null;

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

                if ("email".equals(type)) {
                    if (StandaloneImapClient.getAccountCount(ctx) <= 0) continue;
                    if (cachedSyncEmails == null) {
                        cachedSyncEmails = loadEmailsForM11(ctx, true, null);
                    }
                    String fMode = t.optString("filterMode", "all");
                    String fQ = t.optString("query", "all");
                    boolean autoPlan = t.optBoolean("autoCreatePlan", false);
                    int autoDelMin = t.optInt("autoDeleteAfterMin", -1);

                    Set<String> seenSet = new HashSet<>();
                    JSONArray seenArr = t.optJSONArray("seenIds");
                    if (seenArr != null) {
                        for (int k = 0; k < seenArr.length(); k++) seenSet.add(seenArr.optString(k));
                    }
                    String prevLast = t.optString("lastSeenId", "");
                    if (!prevLast.isEmpty()) seenSet.add(prevLast);

                    List<JSONObject> matches = filterEmailsForTracker(cachedSyncEmails, fMode, fQ);
                    int addedForTrk = 0;
                    for (int mIdx = 0; mIdx < matches.size() && addedForTrk < 5; mIdx++) {
                        JSONObject em = matches.get(mIdx);
                        String key = em.optString("accountId", "") + ":" + em.optString("uid", "");
                        if (key.equals(":") || seenSet.contains(key)) continue;

                        seenSet.add(key);
                        if (seenArr == null) seenArr = new JSONArray();
                        seenArr.put(key);
                        addedForTrk++;

                        String fromNm = em.optString("fromName", "Gönderen");
                        String subj = em.optString("subject", "(Konusuz)");
                        t.put("lastSeenId", key);
                        t.put("lastTitle", fromNm + " — " + subj);
                        M11TrackerStore.appendMissionLog(ctx, "📧", t.optString("name", "E-Posta Takibi"), fromNm + ": " + subj);
                        if (postAlerts) {
                            newAlerts++;
                            PlanAlarmReceiver.postOsNotification(
                                    ctx,
                                    "📧 " + t.optString("name", "Yeni E-Posta"),
                                    fromNm + " — " + subj,
                                    0, "sound_vibrate", "chime", "m11_mail_" + Math.abs(key.hashCode()), false, true
                            );
                        }
                        if (autoPlan) {
                            Calendar c = Calendar.getInstance();
                            c.add(Calendar.MINUTE, 10);
                            JSONObject plan = new JSONObject();
                            plan.put("sourceKey", "m11_mail_" + Math.abs(key.hashCode()));
                            plan.put("title", "📧 " + fromNm + ": " + subj);
                            plan.put("note", "M11 E-Posta Takip Görevi" + (autoDelMin >= 0 ? (" · " + formatAutoDeleteTr(autoDelMin)) : ""));
                            plan.put("date", fmtDate(c));
                            plan.put("times", new JSONArray().put(fmtHm(c)));
                            plan.put("repeat", "once");
                            plan.put("cat", "personal");
                            plan.put("sendToWatch", true);
                            if (autoDelMin >= 0) {
                                plan.put("autoDelete", true);
                                plan.put("autoDeleteAfterMin", autoDelMin);
                            }
                            newPendingPlans.put(plan);
                            newMatchesAdded++;
                        }
                    }
                    // Keep seenIds capped at newest 40 entries
                    if (seenArr != null) {
                        JSONArray trimmed = new JSONArray();
                        int st = Math.max(0, seenArr.length() - 40);
                        for (int k = st; k < seenArr.length(); k++) trimmed.put(seenArr.optString(k));
                        t.put("seenIds", trimmed);
                    }
                } else if ("youtube".equals(type)) {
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
                    String tid = t.optString("teamId", "");
                    if (tid.isEmpty()) tid = t.optString("externalId", "").split("_")[0];
                    String sport = t.optString("sport", "soccer");
                    String league = t.optString("league", "tur.1");
                    String compFilter = t.optString("competitionFilter", "all");
                    int minsBefore = Math.max(0, t.optInt("minutesBefore", 0));
                    int autoDelMin = t.optInt("autoDeleteAfterMin", -1);
                    if (tid.isEmpty()) continue;

                    Set<String> known = new HashSet<>();
                    JSONArray ak = t.optJSONArray("addedKeys");
                    if (ak != null) {
                        for (int k = 0; k < ak.length(); k++) known.add(ak.optString(k));
                    } else {
                        ak = new JSONArray();
                    }
                    Set<String> tbdSet = new HashSet<>();
                    JSONArray tbdArr = t.optJSONArray("tbdKeys");
                    if (tbdArr != null) {
                        for (int k = 0; k < tbdArr.length(); k++) tbdSet.add(tbdArr.optString(k));
                    }

                    JSONArray fixtures = fetchUpcomingFixtures(sport, league, tid, compFilter);
                    long now = System.currentTimeMillis();
                    for (int f = 0; f < Math.min(40, fixtures.length()); f++) {
                        JSONObject fx = fixtures.optJSONObject(f);
                        if (fx == null) continue;
                        long kickoffMs = fx.optLong("kickoffMs", 0L);
                        if (kickoffMs <= now) continue;
                        boolean timeValid = fx.optBoolean("timeValid", true);
                        String lgName = fx.optString("leagueName", "").trim();
                        String fxId = fx.optString("id", String.valueOf(kickoffMs));
                        String srcKey = "m11_match_" + tid + "_" + fxId;

                        boolean wasTbdNowAnnounced = known.contains(srcKey) && tbdSet.contains(srcKey) && timeValid;
                        if (known.contains(srcKey) && !wasTbdNowAnnounced) continue;

                        Calendar calKick = Calendar.getInstance();
                        calKick.setTimeInMillis(kickoffMs);
                        String matchTitle = fx.optString("title", t.optString("name") + " Maçı");

                        JSONObject plan = new JSONObject();
                        plan.put("sourceKey", srcKey);
                        plan.put("updateExisting", true);
                        plan.put("title", ("basketball".equalsIgnoreCase(sport) ? "🏀 " : "⚽ ") + matchTitle);
                        plan.put("repeat", "once");
                        plan.put("cat", "urgent");
                        plan.put("sendToWatch", true);
                        if (autoDelMin >= 0) {
                            plan.put("autoDelete", true);
                            plan.put("autoDeleteAfterMin", autoDelMin);
                        }

                        if (timeValid) {
                            long remMs = kickoffMs - (minsBefore * 60_000L);
                            if (remMs <= now + 60_000L) remMs = kickoffMs;
                            Calendar calRem = Calendar.getInstance();
                            calRem.setTimeInMillis(remMs);
                            String dateIso = fmtDate(calRem);
                            String remHm = fmtHm(calRem);
                            String kickHm = fmtHm(calKick);

                            String noteTxt = (!lgName.isEmpty() ? ("🏆 " + lgName + " · ") : "")
                                    + "Maç saati: " + kickHm
                                    + (minsBefore > 0 ? (" (" + minsBefore + " dk önce alarm)") : "")
                                    + (autoDelMin >= 0 ? (" · " + formatAutoDeleteTr(autoDelMin)) : "");
                            plan.put("note", noteTxt);
                            plan.put("date", dateIso);
                            plan.put("times", new JSONArray().put(remHm));
                            tbdSet.remove(srcKey);
                            scheduleBackgroundMatchAlarm(ctx, srcKey, plan.optString("title"), noteTxt, calRem, remHm);
                            M11TrackerStore.appendMissionLog(ctx, "⚽",
                                    wasTbdNowAnnounced ? ("Maç saati açıklandı: " + matchTitle) : ("Yeni maç planlandı: " + matchTitle),
                                    dateIso + " " + kickHm);
                        } else {
                            String dateIso = fmtDate(calKick);
                            plan.put("note", (!lgName.isEmpty() ? ("🏆 " + lgName + " · ") : "") + "Saat henüz açıklanmadı — açıklanınca M11 otomatik güncelleyecek");
                            plan.put("date", dateIso);
                            plan.put("times", new JSONArray());
                            tbdSet.add(srcKey);
                            M11TrackerStore.appendMissionLog(ctx, "⚽", "Yeni maç eklendi (saat bekleniyor): " + matchTitle, dateIso);
                        }

                        newPendingPlans.put(plan);
                        if (!known.contains(srcKey)) {
                            ak.put(srcKey);
                            known.add(srcKey);
                        }
                        t.put("lastTitle", plan.optString("title"));
                        newMatchesAdded++;
                    }
                    t.put("addedKeys", ak);
                    JSONArray nextTbd = new JSONArray();
                    for (String k : tbdSet) nextTbd.put(k);
                    t.put("tbdKeys", nextTbd);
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
                } else if ("x".equals(type)) {
                    String handle = t.optString("externalId", t.optString("query", "")).replace("@", "").trim();
                    if (handle.isEmpty()) continue;
                    JSONObject xData = fetchXAccountSyndication(handle, false);
                    JSONArray posts = xData != null ? xData.optJSONArray("posts") : null;
                    if (posts != null && posts.length() > 0) {
                        JSONObject latest = posts.getJSONObject(0);
                        String pid = latest.optString("id", "");
                        String ptxt = latest.optString("text", "");
                        String prev = t.optString("lastSeenId", "");
                        if (!pid.isEmpty() && !pid.equals(prev)) {
                            t.put("lastSeenId", pid);
                            t.put("lastTitle", ptxt.length() > 110 ? ptxt.substring(0, 110) + "..." : ptxt);
                            M11TrackerStore.appendMissionLog(ctx, "𝕏", "@" + handle + " yeni paylaşım!", t.optString("lastTitle", ""));
                            if (!prev.isEmpty() && postAlerts) {
                                newAlerts++;
                                PlanAlarmReceiver.postOsNotification(
                                        ctx,
                                        "𝕏 @" + handle,
                                        t.optString("lastTitle", "Yeni paylaşım"),
                                        0, "sound_vibrate", "chime", "m11_x_" + pid, false, true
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
    private static JSONObject runDeterministicTurkishNlu(Context ctx, String msg, JSONArray plansList, JSONObject appCtx) {
        JSONObject d = new JSONObject();
        JSONArray acts = new JSONArray();
        try {
            String low = foldTr(msg);
            d.put("actions", acts);

            if (mentionsEmailIntent(low)) {
                JSONObject emAct = inferEmailActionFromTurkish(msg);
                if (emAct != null) {
                    acts.put(emAct);
                    return d;
                }
            }
            JSONObject memOrXOffline = inferMemoryOrXCommand(ctx, msg, low, null);
            if (memOrXOffline != null) {
                acts.put(memOrXOffline);
                d.put("reply", "");
                return d;
            }
            if (low.contains("gorevlerim") || low.contains("takiplerim") || low.contains("neleri takip")) {
                acts.put(new JSONObject().put("type", "LIST_MISSIONS"));
                return d;
            }
            if (isDeleteOrClearVerb(low) && isMissionOnlyDelete(low)) {
                JSONObject mDel = inferMissionDeleteAction(msg);
                if (mDel != null) {
                    acts.put(mDel);
                    return d;
                }
            }
            JSONObject ctxAppAct = inferContextualAppAction(msg, plansList);
            if (ctxAppAct != null && ("CLEAR_NOTIFICATIONS".equals(ctxAppAct.optString("type")) || "EMPTY_TRASH".equals(ctxAppAct.optString("type")) || "UNDO_DELETE".equals(ctxAppAct.optString("type")))) {
                acts.put(ctxAppAct);
                d.put("reply", "");
                return d;
            }
            if (isSubFieldDelete(low) && ctxAppAct != null) {
                acts.put(ctxAppAct);
                d.put("reply", "");
                return d;
            }
            if (isDeleteOrClearVerb(low) && !M11LifeCommands.isLifeDeleteOrClear(low)) {
                JSONObject delPlanAct = inferPlanDeleteAction(msg);
                if (delPlanAct != null) {
                    acts.put(delPlanAct);
                    d.put("reply", "");
                    return d;
                }
            }
            if (ctxAppAct != null && !M11LifeCommands.isLifeDeleteOrClear(low)) {
                acts.put(ctxAppAct);
                d.put("reply", "");
                return d;
            }
            JSONObject newCmdOffline = inferNewUtilityCommand(msg, low, plansList);
            if (newCmdOffline != null) {
                acts.put(newCmdOffline);
                d.put("reply", "");
                return d;
            }
            if (!low.contains("hatirlatma ekle") && !low.contains("hatirlatma kur") && !low.contains("hatirlatma olustur")) {
                JSONObject lifeOffline = M11LifeCommands.tryMatchAndExecute(ctx, msg, low, plansList, appCtx);
                if (lifeOffline != null) {
                    acts.put(lifeOffline);
                    d.put("reply", "");
                    return d;
                }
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
                    acts.put(new JSONObject()
                            .put("type", "TRACK_TEAM")
                            .put("query", tm)
                            .put("competitionFilter", detectCompetitionFilter(msg))
                            .put("minutesBefore", extractMinutesBeforeFromTurkish(msg))
                            .put("autoDeleteAfterMin", extractAutoDeleteAfterMinutes(msg)));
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
                String topic = stripAutoDeletePhrase(msg).replaceAll("(?i)(gelişmelerini|gelismelerini|gelişmeleri|gelismeleri|takip et|haber ver|hatırlat|hatirlat|hatırlar|bana|lütfen)", "").trim();
                if (!topic.isEmpty()) {
                    acts.put(new JSONObject()
                            .put("type", "TRACK_TOPIC")
                            .put("query", topic)
                            .put("autoDeleteAfterMin", extractAutoDeleteAfterMinutes(msg)));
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

    private static final String[] TR_MONTH_KEYS = {
            "ocak", "subat", "mart", "nisan", "mayis", "haziran",
            "temmuz", "agustos", "eylul", "ekim", "kasim", "aralik"
    };

    private static boolean extractTurkishExplicitDate(String rawMsg, Calendar cal) {
        if (rawMsg == null || rawMsg.trim().isEmpty()) return false;
        String low = foldTr(rawMsg);
        Calendar now = Calendar.getInstance();

        // 1) Relative days / weeks ("3 gün sonra", "2 hafta sonra", "yarın", "öbür gün")
        Matcher mDays = Pattern.compile("\\b(\\d{1,3})\\s*gun\\s*sonra\\b").matcher(low);
        if (mDays.find()) {
            cal.add(Calendar.DAY_OF_YEAR, Integer.parseInt(mDays.group(1)));
            return true;
        }
        Matcher mWeeks = Pattern.compile("\\b(\\d{1,2})\\s*hafta\\s*sonra\\b").matcher(low);
        if (mWeeks.find()) {
            cal.add(Calendar.DAY_OF_YEAR, Integer.parseInt(mWeeks.group(1)) * 7);
            return true;
        }
        if (low.contains("obur gun") || low.contains("ertesi gun")) {
            cal.add(Calendar.DAY_OF_YEAR, 2);
            return true;
        }
        if (low.contains("yarin")) {
            cal.add(Calendar.DAY_OF_YEAR, 1);
            return true;
        }

        // 2) Turkish month name ("6 Ocak", "6 ocaktaki", "6 ocaktraki", "15 Ocak 2027", "5 Şubat'ta", "20 Mart tarihinde")
        Matcher mTrMonth = Pattern.compile("\\b(0?[1-9]|[12]\\d|3[01])\\s*(ocak|subat|mart|nisan|mayis|haziran|temmuz|agustos|eylul|ekim|kasim|aralik)[a-z'’]*(?:\\s+(20\\d{2}))?").matcher(low);
        if (mTrMonth.find()) {
            int day = Integer.parseInt(mTrMonth.group(1));
            String monStr = mTrMonth.group(2);
            int monIdx = -1;
            for (int i = 0; i < TR_MONTH_KEYS.length; i++) {
                if (TR_MONTH_KEYS[i].equals(monStr)) { monIdx = i; break; }
            }
            if (monIdx >= 0) {
                int yr = mTrMonth.group(3) != null ? Integer.parseInt(mTrMonth.group(3)) : now.get(Calendar.YEAR);
                cal.set(Calendar.YEAR, yr);
                cal.set(Calendar.MONTH, monIdx);
                cal.set(Calendar.DAY_OF_MONTH, Math.min(day, cal.getActualMaximum(Calendar.DAY_OF_MONTH)));
                if (mTrMonth.group(3) == null && fmtDate(cal).compareTo(fmtDate(now)) < 0) {
                    cal.add(Calendar.YEAR, 1);
                }
                return true;
            }
        }

        // 3) ISO date ("2027-01-15")
        Matcher mIso = Pattern.compile("\\b(20\\d{2})-(0?[1-9]|1[0-2])-(0?[1-9]|[12]\\d|3[01])\\b").matcher(low);
        if (mIso.find()) {
            cal.set(Calendar.YEAR, Integer.parseInt(mIso.group(1)));
            cal.set(Calendar.MONTH, Integer.parseInt(mIso.group(2)) - 1);
            cal.set(Calendar.DAY_OF_MONTH, Integer.parseInt(mIso.group(3)));
            return true;
        }

        // 4) Numeric Turkish date ("15.01.2027", "15/01/2027", "15.01", avoiding "saat 10.05")
        Matcher mNum = Pattern.compile("(?<!saat\\s)\\b(0?[1-9]|[12]\\d|3[01])[./-](0?[1-9]|1[0-2])(?:[./-](20\\d{2}))?\\b").matcher(low);
        if (mNum.find()) {
            int day = Integer.parseInt(mNum.group(1));
            int mon = Integer.parseInt(mNum.group(2)) - 1;
            int yr = mNum.group(3) != null ? Integer.parseInt(mNum.group(3)) : now.get(Calendar.YEAR);
            // Guard against clock times like "09.10" when no year and explicitly paired with colon/time context
            boolean looksLikeClock = mNum.group(3) == null && (low.contains("saat " + mNum.group(0)) || low.contains("sabah " + mNum.group(0)) || low.contains("aksam " + mNum.group(0)));
            if (!looksLikeClock) {
                cal.set(Calendar.YEAR, yr);
                cal.set(Calendar.MONTH, mon);
                cal.set(Calendar.DAY_OF_MONTH, Math.min(day, cal.getActualMaximum(Calendar.DAY_OF_MONTH)));
                if (mNum.group(3) == null && fmtDate(cal).compareTo(fmtDate(now)) < 0) {
                    cal.add(Calendar.YEAR, 1);
                }
                return true;
            }
        }

        // 5) Turkish weekday name ("pazartesi", "salı", "çarşamba", "perşembe", "cuma", "cumartesi", "pazar")
        String[] wds = {"pazar", "pazartesi", "sali", "carsamba", "persembe", "cuma", "cumartesi"};
        for (int i = 0; i < wds.length; i++) {
            // Check exact word so "pazar" doesn't match "pazartesi"
            if (Pattern.compile("\\b" + wds[i] + "\\b").matcher(low).find() && !low.contains("her " + wds[i])) {
                int targetCalDow = i + 1; // Calendar.SUNDAY=1 .. Calendar.SATURDAY=7
                int diff = (targetCalDow - now.get(Calendar.DAY_OF_WEEK) + 7) % 7;
                if (diff == 0) diff = 7;
                if (low.contains("haftaya") && diff < 5) diff += 7;
                cal.add(Calendar.DAY_OF_YEAR, diff);
                return true;
            }
        }

        if (low.contains("haftaya")) {
            cal.add(Calendar.DAY_OF_YEAR, 7);
            return true;
        }
        return false;
    }

    private static final String[][] TR_SPOKEN_HOURS = {
            {"yirmi uc", "23"}, {"yirmi iki", "22"}, {"yirmi bir", "21"}, {"yirmi", "20"},
            {"on dokuz", "19"}, {"on sekiz", "18"}, {"on yedi", "17"}, {"on alti", "16"},
            {"on bes", "15"}, {"on dort", "14"}, {"on uc", "13"}, {"on iki", "12"},
            {"on bir", "11"}, {"dokuz", "9"}, {"sekiz", "8"}, {"yedi", "7"},
            {"alti", "6"}, {"bes", "5"}, {"dort", "4"}, {"uc", "3"}, {"iki", "2"},
            {"bir", "1"}, {"on", "10"}
    };

    private static String normalizeSpokenTurkishNumbersForTime(String folded) {
        if (folded == null || folded.isEmpty()) return "";
        String s = folded;
        for (String[] pair : TR_SPOKEN_HOURS) {
            String word = pair[0];
            String num = pair[1];
            // Convert spoken Turkish number words when preceded by a time/period keyword (e.g. "aksam sekizde", "saatini dokuza", "saati sekiz yap")
            s = s.replaceAll("((?:ogleden\\s+sonra|sabah|oglen|ikindi|aksam|gece|saatini|saati|saat)\\s+)" + word + "(?=$|\\s|['’]?(?:da|de|ta|te|ya|ye|a|e)\\b)", "$1" + num);
            // Also handle "sekiz bucuk" / "dokuz ceyrek"
            s = s.replaceAll("\\b" + word + "(?=\\s+(?:bucuk|ceyrek))", num);
        }
        return s;
    }

    private static String detectTurkishDayPeriod(String low) {
        if (low == null || low.isEmpty()) return "";
        boolean hasSabah = low.contains("sabah");
        boolean hasAksam = low.contains("aksam");
        boolean hasGece = low.contains("gece");
        boolean hasOglSonra = low.contains("ogleden sonra") || low.contains("ikindi");
        boolean hasOglen = low.contains("oglen") && !hasOglSonra;
        int cnt = (hasSabah ? 1 : 0) + (hasAksam ? 1 : 0) + (hasGece ? 1 : 0) + (hasOglSonra ? 1 : 0) + (hasOglen ? 1 : 0);
        if (cnt != 1) return ""; // Multiple periods (e.g. "sabah 8 ve akşam 8") -> handle per occurrence!
        if (hasSabah) return "sabah";
        if (hasAksam) return "aksam";
        if (hasGece) return "gece";
        if (hasOglSonra) return "ogleden_sonra";
        if (hasOglen) return "oglen";
        return "";
    }

    private static int adjustHourForTurkishPeriod(int h, String period) {
        if (h < 0 || h > 23 || period == null || period.isEmpty()) return h;
        String p = period.replace(' ', '_');
        if ("aksam".equals(p)) {
            if (h >= 1 && h <= 11) return h + 12;
        } else if ("gece".equals(p)) {
            if (h == 12) return 0;
            if (h >= 6 && h <= 11) return h + 12;
        } else if ("ogleden_sonra".equals(p) || "ikindi".equals(p) || "oglen".equals(p)) {
            if (h >= 1 && h <= 7) return h + 12;
        } else if ("sabah".equals(p)) {
            if (h >= 13 && h <= 23) return h - 12;
        }
        return h;
    }

    private static List<String> extractTurkishTimes(String rawMsg, Calendar cal) {
        List<String> times = new ArrayList<>();
        if (rawMsg == null || rawMsg.trim().isEmpty()) return times;
        String low = normalizeSpokenTurkishNumbersForTime(foldTr(rawMsg));
        String globalPeriod = detectTurkishDayPeriod(low);

        // 1) Relative offsets ("15 dk sonra", "2 saat sonra")
        Matcher mRelMin = Pattern.compile("\\b(\\d{1,3})\\s*(dk|dakika)\\s*sonra\\b").matcher(low);
        Matcher mRelHr = Pattern.compile("\\b(\\d{1,2})\\s*(sa|saat)\\s*sonra\\b").matcher(low);
        if (mRelMin.find()) {
            cal.add(Calendar.MINUTE, Integer.parseInt(mRelMin.group(1)));
            times.add(fmtHm(cal));
            return times;
        }
        if (mRelHr.find()) {
            cal.add(Calendar.HOUR_OF_DAY, Integer.parseInt(mRelHr.group(1)));
            times.add(fmtHm(cal));
            return times;
        }

        // 2) Full Turkish clock matcher handling ALL orders:
        //    "akşam 8", "akşam saat 8", "saatini 18 yap", "saati 15.00 değiştir", "saatini 14 30 yap",
        //    "akşam 8:30", "akşam saat 8 buçuk", "sabah 7'de", "18'e al", "20'ye çek", "19:45", "öğleden sonra 3"
        Pattern clockPat = Pattern.compile(
                "(?:\\b(ogleden\\s+sonra|sabah|oglen|ikindi|aksam|gece)(?:ki)?\\s+)?(?:\\b(saatini|saati|saat)\\s+)?\\b(2[0-3]|[01]?\\d)(?!\\d)(?:([:.])([0-5]\\d)|\\s*(bucuk|ceyrek\\s+gece|ceyrek\\s+kala))?(?:['’]?(da|de|ta|te|ya|ye|a|e))?(?:\\s+(ogleden\\s+sonra|sabah|oglen|ikindi|aksam|gece)\\b)?"
        );
        Matcher m = clockPat.matcher(low);
        Set<String> seen = new HashSet<>();
        while (m.find()) {
            String prePeriod = m.group(1);
            String saatKw = m.group(2);
            String hStr = m.group(3);
            String sep = m.group(4);
            String mStr = m.group(5);
            String frac = m.group(6);
            String suffix = m.group(7);
            String postPeriod = m.group(8);

            int afterIdx = m.end();
            String tail = afterIdx < low.length() ? low.substring(afterIdx).trim() : "";
            boolean followedByDateOrDurUnit = tail.matches("^(ocak|subat|mart|nisan|mayis|haziran|temmuz|agustos|eylul|ekim|kasim|aralik|gun|hafta|dk|dakika|yil)\\b.*");
            if (saatKw == null && sep == null && frac == null && followedByDateOrDurUnit) {
                continue;
            }

            boolean hasStrongClockSignal = (prePeriod != null) || (saatKw != null) || (":".equals(sep))
                    || (frac != null) || (postPeriod != null);
            if (!hasStrongClockSignal) {
                if (".".equals(sep) && mStr != null) {
                    int hVal = Integer.parseInt(hStr);
                    int mVal = Integer.parseInt(mStr);
                    // ".00" is NEVER a month (months are 01..12)! And if not followed by year (e.g. .2027), accept >12 min or hour>=13 with edit/clock context
                    boolean followedByYear = tail.startsWith(".20") || tail.startsWith("/20") || tail.startsWith("-20");
                    if (followedByYear) continue;
                    if (mVal != 0 && mVal <= 12 && hVal <= 31 && !low.contains("saat")) continue;
                } else if (suffix != null && (suffix.equals("a") || suffix.equals("e") || suffix.equals("ya") || suffix.equals("ye"))
                        && (low.contains("al") || low.contains("cek") || low.contains("degistir") || low.contains("deistir") || low.contains("duzelt") || low.contains("saat"))) {
                    // e.g. "Melih'i 18'e al", "saatini 20'ye çek", "8'e değiştir"
                    if (followedByDateOrDurUnit) continue;
                } else {
                    continue;
                }
            }

            int h = Integer.parseInt(hStr);
            int min = 0;
            if (mStr != null) {
                min = Integer.parseInt(mStr);
            } else if (frac != null) {
                if (frac.contains("bucuk")) min = 30;
                else if (frac.contains("gece")) min = 15;
                else if (frac.contains("kala")) {
                    h = (h + 23) % 24;
                    min = 45;
                }
            } else if ((saatKw != null || prePeriod != null) && suffix == null) {
                // Handle voice-recognized space-separated minutes ("saati 14 30 yap", "akşam 8 30")
                Matcher mSpMin = Pattern.compile("^([0-5]\\d)(?!\\s*(?:ocak|subat|mart|nisan|mayis|haziran|temmuz|agustos|eylul|ekim|kasim|aralik|gun|hafta|dk|dakika|yil))\\b").matcher(tail);
                if (mSpMin.find()) {
                    min = Integer.parseInt(mSpMin.group(1));
                }
            }

            String effPeriod = prePeriod != null ? prePeriod.replaceAll("\\s+", "_")
                    : (postPeriod != null ? postPeriod.replaceAll("\\s+", "_") : globalPeriod);
            h = adjustHourForTurkishPeriod(h, effPeriod);

            if (h >= 0 && h <= 23 && min >= 0 && min <= 59) {
                String hm = String.format(Locale.ROOT, "%02d:%02d", h, min);
                if (seen.add(hm)) times.add(hm);
            }
        }

        // 2b) Fallback for reordered edit phrases like "saati değiştir 18", "saatini 20 olarak değiştir", "saati deiştişr 15 30"
        if (times.isEmpty() && (low.contains("saat") || EDIT_VERB_PAT.matcher(low).find())) {
            Matcher mLate = Pattern.compile("\\b(?:saatini|saati|saat)\\s+(?:de[g]?i[s]+[a-z]*|duzelt\\w*|duzenle\\w*|guncelle\\w*|ayarla\\w*|olarak|yeni|lutfen|yap\\w*|\\s)*\\b(2[0-3]|[01]?\\d)(?!\\d)(?:\\s*[:.\\s]\\s*([0-5]\\d))?(?:['’]?(?:da|de|ta|te|ya|ye|a|e))?(?!\\s*(?:ocak|subat|mart|nisan|mayis|haziran|temmuz|agustos|eylul|ekim|kasim|aralik|gun|hafta|dk|dakika|yil))\\b").matcher(low);
            if (mLate.find()) {
                int h = adjustHourForTurkishPeriod(Integer.parseInt(mLate.group(1)), globalPeriod);
                int min = mLate.group(2) != null ? Integer.parseInt(mLate.group(2)) : 0;
                if (h >= 0 && h <= 23 && min >= 0 && min <= 59) {
                    times.add(String.format(Locale.ROOT, "%02d:%02d", h, min));
                }
            }
        }

        // 3) Standalone day period with no number ("akşam ilaç hatırlat" -> 20:00, "yarın sabah ..." -> 09:00)
        if (times.isEmpty() && !globalPeriod.isEmpty()) {
            if ("sabah".equals(globalPeriod)) times.add("09:00");
            else if ("oglen".equals(globalPeriod)) times.add("12:30");
            else if ("ogleden_sonra".equals(globalPeriod)) times.add("15:00");
            else if ("aksam".equals(globalPeriod)) times.add("20:00");
            else if ("gece".equals(globalPeriod)) times.add("22:30");
        }
        return times;
    }

    public static String cleanPlanTitle(String rawTitle) {
        if (rawTitle == null) return "";
        String s = rawTitle.trim();
        if (s.isEmpty()) return "";

        // 0) If user quoted a specific title ("Melih" adında / 'Melih' isminde)
        Matcher mQuote = Pattern.compile("[\"'“”‘’]([^\"'“”‘’]{1,80})[\"'“”‘’]\\s*(?:ad[ıi]nda|isminde|ad[ıi]yla|ismiyle|diye|ba[şs]l[ıi]kl[ıi])", Pattern.CASE_INSENSITIVE).matcher(s);
        if (mQuote.find()) {
            String q = stripTurkishVoiceFillers(mQuote.group(1).trim());
            if (!q.isEmpty()) return capitalizeTr(q);
        }

        // 1) Strip auto-delete clauses & vocal hesitation fillers FIRST
        s = stripAutoDeletePhrase(s);
        s = stripTurkishVoiceFillers(s);

        // 2) Remove explicit dates, relative days, weekday markers & ALL sabah/akşam/spoken times
        s = s.replaceAll("(?i)\\b20\\d{2}-(0?[1-9]|1[0-2])-(0?[1-9]|[12]\\d|3[01])(?:['’]?(?:da|de|ta|te|nda|nde))?\\b", " ");
        s = s.replaceAll("(?i)\\b(0?[1-9]|[12]\\d|3[01])[./-](0?[1-9]|1[0-2])(?:[./-]20\\d{2})?(?:['’]?(?:da|de|ta|te|nda|nde))?\\b", " ");
        s = s.replaceAll("(?i)\\b(0?[1-9]|[12]\\d|3[01])\\s+(?:ocak|[şs]ubat|mart|nisan|may[ıi]s|haziran|temmuz|a[ğg]ustos|eyl[üu]l|ekim|kas[ıi]m|aral[ıi]k)(?:\\s+20\\d{2})?(?:['’]?(?:ta|te|da|de|a|e))?\\b", " ");
        s = s.replaceAll("(?i)\\b\\d{1,3}\\s*(?:dk|dakika|sa|saat|g[üu]n|hafta)\\s*sonra\\b", " ");
        s = s.replaceAll("(?i)\\b(?:[öo][ğg]leden\\s+sonra|sabah|[öo][ğg]len|ikindi|ak[şs]am|gece|saat)\\s+(?:saat\\s+)?(?:yirmi\\s+(?:[üu][çc]|iki|bir)|on\\s+(?:dokuz|sekiz|yedi|alt[ıi]|be[şs]|d[öo]rt|[üu][çc]|iki|bir)|yirmi|dokuz|sekiz|yedi|alt[ıi]|be[şs]|d[öo]rt|[üu][çc]|iki|bir|on)(?:\\s*(?:bu[çc]uk|[çc]eyrek\\s+ge[çc]e|[çc]eyrek\\s+kala))?(?:['’]?(?:da|de|ta|te|a|e))?\\b", " ");
        s = s.replaceAll("(?i)\\b(?:[öo][ğg]leden\\s+sonra|sabah|[öo][ğg]len|ikindi|ak[şs]am|gece)(?:ki)?\\s+(?:saat\\s+)?\\d{1,2}(?:[:.]\\d{2}|\\s*(?:bu[çc]uk|[çc]eyrek\\s+ge[çc]e|[çc]eyrek\\s+kala))?(?:['’]?(?:da|de|ta|te|a|e))?\\b", " ");
        s = s.replaceAll("(?i)\\bsaat\\s+\\d{1,2}(?:[:.]\\d{2}|\\s*(?:bu[çc]uk|[çc]eyrek\\s+ge[çc]e|[çc]eyrek\\s+kala))?(?:['’]?(?:da|de|ta|te|a|e))?(?:\\s+(?:[öo][ğg]leden\\s+sonra|sabah|[öo][ğg]len|ikindi|ak[şs]am|gece))?\\b", " ");
        s = s.replaceAll("(?i)\\b([01]?\\d|2[0-3])[:.]\\d{2}(?:['’]?(?:da|de|ta|te|a|e))?(?:\\s+(?:[öo][ğg]leden\\s+sonra|sabah|[öo][ğg]len|ikindi|ak[şs]am|gece))?\\b", " ");
        s = s.replaceAll("(?i)\\b([01]?\\d|2[0-3])(?:\\s*(?:bu[çc]uk|[çc]eyrek\\s+ge[çc]e|[çc]eyrek\\s+kala))?(?:['’]?(?:da|de|ta|te))?\\s+(?:[öo][ğg]leden\\s+sonra|sabah|[öo][ğg]len|ikindi|ak[şs]am|gece)\\b", " ");
        s = s.replaceAll("(?i)\\b(?:her\\s+g[üu]n|hafta\\s*i[çc]i|[öo]b[üu]r\\s+g[üu]n|ertesi\\s+g[üu]n|yar[ıi]n|bug[üu]n|haftaya|bu\\s+ak[şs]am|bu\\s+gece|bu\\s+sabah|[öo][ğg]leden\\s+sonra|sabah|[öo][ğg]len|ikindi|ak[şs]am|gece)\\b", " ");
        s = s.replaceAll("(?i)\\b(?:pazartesi|sal[ıi]|[çc]ar[şs]amba|per[şs]embe|cuma|cumartesi|pazar)\\s*(?:g[üu]n[üu](?:nde|ne)?)?\\b", " ");

        // 3) Strip Turkish naming, request & date framing words
        s = s.replaceAll("(?i)(?:^|\\s)(?:hat[ıi]rlatman[ıi]n\\s+ad[ıi]|hat[ıi]rlatma\\s+ad[ıi]|ad[ıi]nda|isminde|ad[ıi]yla|ismiyle|ba[şs]l[ıi]kl[ıi]|ba[şs]l[ıi][ğg][ıi]yla|konulu|diye|olarak|olsun|olacak\\s+[şs]ekilde|ad[ıi]n[ıi]|ismini|ad[ıi]|ismi|o\\s+tarihte|o\\s+tarihde|bu\\s+tarihte|bu\\s+tarihde|tarihinde|tarihde|tarihte|tarihine|tarihli|g[üu]n[üu]nde|g[üu]n[üu]ne|saatsiz|alarms[ıi]z|hat[ıilr]{1,5}at\\w*|hat[ıi]rla\\w*|alarm\\s+kur\\w*|alarm[ıi]|alarm|plan\\s+ekle\\w*|plan[ıi]|plan|ekleyebilir\\s*misin|ekler\\s*misin|ekleyelim|ekle\\w*|kurabilir\\s*misin|kurar\\s*m[ıi]s[ıi]n|kur|olu[şs]tur\\w*|yapar\\s*m[ıi]s[ıi]n|yap|koy|kaydet\\w*|unutma\\w*|not\\s+al\\w*|not\\s+et\\w*|bana|benim\\s+i[çc]in|l[üu]tfen|bir\\s+tane|bir\\s+adet|saat)(?=$|\\s|[.,!?;:])", " ");
        // Run voice filler cleaner a second time in case fillers sat right after a removed date/time!
        s = stripTurkishVoiceFillers(s);
        for (int pass = 0; pass < 2; pass++) {
            s = s.replaceAll("(?i)^\\s*(?:sadece|hemen|[şs]imdi|herhangi|bir|yeni|olan|i[çc]in|ve|ile|de|da|ta|te)\\s+", " ");
            s = s.replaceAll("(?i)\\s+(?:olan|bir|yeni|i[çc]in|de|da|ta|te|hemen|[şs]imdi)\\s*$", " ");
        }
        s = s.replaceAll("(?i)(?:^|\\s)['’](?:da|de|ta|te|nda|nde|a|e)\\b", " ");
        s = s.replaceAll("^\\s*[.,:;\\-–—'’\"!?]+\\s*", "");
        s = s.replaceAll("\\s*[.,:;\\-–—'’\"!?]+\\s*$", "");
        s = s.replaceAll("\\s+", " ").trim();
        // If only generic framing words remain (e.g. "sadece hatırlatma ekle" -> "sadece"), return empty -> fallback "Hatırlatma"
        if (foldTr(s).matches("^(?:sadece|yeni|bir|bos|normal|basit|rastgele|hemen|simdi|saatsiz|alarmsiz|herhangi|tane|adet|ve|ile|icin|de|da|bu|su|o|\\s)+$")) {
            return "";
        }

        return s.isEmpty() ? "" : capitalizeTr(s);
    }

    public static String stripTurkishVoiceFillers(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "";
        String s = " " + raw.trim() + " ";
        // Repeat up to 3 passes so stacked fillers ("eee aaa ııı şey yani melih") vanish completely!
        for (int pass = 0; pass < 3; pass++) {
            // Elongated hesitation vowels/hum sounds & spoken fillers (word-bounded so real words are NEVER harmed!)
            s = s.replaceAll("(?i)(?<=\\s|[.,!?;:])(?:e{2,}|a{2,}|[ıi]{2,}|[öo]{2,}|[üu]{2,}|m{2,}|h+[ıi]?m+|e+h+|u+f+|o+f+|y+a+|[şs]+e+y+|yani|i[şs]te|hadi|hey|merhaba|selam|alo|m11|asistan|bi\\s+de|bide|bir\\s+de|mesela|hani|asl[ıi]nda|galiba|san[ıi]r[ıi]m|b[öo]yle|[şs][öo]yle|dinle|bak)(?=\\s|[.,!?;:]|$)", " ");
            // Single-letter vocal stutter ONLY at the very start ("e melih", "a yarın", "ı saat")
            s = s.replaceAll("(?i)^\\s+(?:e|a|ı|i|o|ö|u|ü|bi)(?=\\s+)", " ");
            s = s.replaceAll("\\s+", " ");
        }
        return s.trim();
    }

    private static void sanitizeEditOrRescheduleAction(JSONObject act, String originalUserMsg, JSONArray plansList) {
        if (act == null) return;
        try {
            String msgLow = originalUserMsg != null ? foldTr(originalUserMsg) : "";

            // 1) Normalize common LLM field aliases
            String target = optCleanStr(act, "target");
            if (target.isEmpty()) target = optCleanStr(act, "id");
            if (target.isEmpty()) target = optCleanStr(act, "planId");
            if (target.isEmpty()) target = optCleanStr(act, "plan_id");
            if (target.isEmpty()) target = optCleanStr(act, "oldTitle");
            if (target.isEmpty()) target = optCleanStr(act, "old_title");
            if (target.isEmpty()) target = optCleanStr(act, "originalTitle");
            if (target.isEmpty()) target = optCleanStr(act, "query");
            if (!target.isEmpty()) act.put("target", target);

            String newTitle = optCleanStr(act, "newTitle");
            if (newTitle.isEmpty()) newTitle = optCleanStr(act, "new_title");
            if (newTitle.isEmpty()) newTitle = optCleanStr(act, "newName");
            if (newTitle.isEmpty() && !target.isEmpty()) {
                String altTitle = optCleanStr(act, "title");
                if (!altTitle.isEmpty() && !foldTr(altTitle).equals(foldTr(target))) newTitle = altTitle;
            }
            if (!newTitle.isEmpty()) {
                String cleanedNt = cleanPlanTitle(newTitle);
                act.put("newTitle", !cleanedNt.isEmpty() ? cleanedNt : newTitle);
            } else {
                act.remove("newTitle");
            }

            if (!act.has("snoozeMinutes")) {
                int sn = act.optInt("snooze_minutes", act.optInt("delayMinutes", 0));
                if (sn > 0) act.put("snoozeMinutes", sn);
            }

            String matchDate = optCleanStr(act, "matchDate");
            if (matchDate.isEmpty()) matchDate = optCleanStr(act, "sourceDate");
            if (matchDate.isEmpty()) matchDate = optCleanStr(act, "oldDate");
            if (matchDate.isEmpty()) matchDate = optCleanStr(act, "fromDate");
            if (!matchDate.isEmpty()) {
                String normMd = normalizeIsoDateOrFallback(matchDate, "");
                if (!normMd.isEmpty()) act.put("matchDate", normMd);
                else act.remove("matchDate");
            }

            // 2) Validate & clean target / scope using plansList + bulk cues + contextual refs
            String scope = optCleanStr(act, "scope").toLowerCase(Locale.ROOT);
            String tLow = foldTr(target);
            boolean msgBulk = originalUserMsg != null && isBulkPlanScopeCue(msgLow);
            if ("all".equals(scope) || "all".equals(tLow) || "hepsi".equals(tLow) || "tumu".equals(tLow) || "tum".equals(tLow) || "butun".equals(tLow) || "*".equals(tLow)) {
                act.put("scope", "all");
                act.put("target", "");
                act.put("allMatches", true);
            } else if (msgBulk) {
                act.put("allMatches", true);
                String bulkKw = extractBulkTargetKeyword(originalUserMsg);
                if ("today".equals(scope) || "tomorrow".equals(scope) || "date".equals(scope) || "category".equals(scope)) {
                    // Keep LLM's specific bulk scope
                } else if (!bulkKw.isEmpty()) {
                    act.put("scope", "match");
                    act.put("target", bulkKw);
                } else if (target.isEmpty() || target.startsWith("pl_") || isContextualPlanRef(tLow)) {
                    act.put("scope", "all");
                    act.put("target", "");
                }
            } else if ("last_added".equals(scope) || isContextualPlanRef(tLow)) {
                act.put("scope", "last_added");
                act.put("target", "");
            } else if (target.isEmpty() && originalUserMsg != null) {
                JSONObject matched = findExistingPlanInMessage(originalUserMsg, plansList, act.optString("matchDate", ""));
                if (matched != null) {
                    act.put("scope", "match");
                    act.put("target", matched.optString("id", matched.optString("title", "")));
                } else if (isContextualPlanRef(msgLow)) {
                    act.put("scope", "last_added");
                }
            }

            // 3) Validate date (NEVER overwrite with invalid "YYYY-MM-DD" or "null"!)
            if (act.has("date")) {
                String rawD = optCleanStr(act, "date");
                String normD = normalizeIsoDateOrFallback(rawD, "");
                if (!normD.isEmpty()) act.put("date", normD);
                else act.remove("date");
            }

            // 4) Normalize times (accepts string `time` or array `times`, fixes sabah/akşam AM/PM, fills missing times from user msg!)
            JSONArray ts = act.optJSONArray("times");
            if (ts == null) {
                String singleT = optCleanStr(act, "time");
                if (singleT.isEmpty()) singleT = optCleanStr(act, "times");
                if (!singleT.isEmpty()) {
                    ts = new JSONArray();
                    for (String part : singleT.split("[,;\\s]+")) {
                        if (!part.trim().isEmpty()) ts.put(part.trim());
                    }
                }
            }
            JSONArray fixedTs = new JSONArray();
            String period = !msgLow.isEmpty() ? detectTurkishDayPeriod(msgLow) : "";
            if (ts != null) {
                for (int i = 0; i < ts.length(); i++) {
                    String hm = ts.optString(i, "").trim().replace('.', ':');
                    if (hm.matches("^([01]?\\d|2[0-3]):[0-5]\\d$")) {
                        String[] sp = hm.split(":");
                        int h = Integer.parseInt(sp[0]);
                        int m = Integer.parseInt(sp[1]);
                        if (!period.isEmpty()) h = adjustHourForTurkishPeriod(h, period);
                        fixedTs.put(String.format(Locale.ROOT, "%02d:%02d", h, m));
                    } else if (hm.matches("^([01]?\\d|2[0-3])$")) {
                        int h = Integer.parseInt(hm);
                        if (!period.isEmpty()) h = adjustHourForTurkishPeriod(h, period);
                        fixedTs.put(String.format(Locale.ROOT, "%02d:00", h));
                    }
                }
            }
            boolean wantsAlarmOff = msgLow.contains("saatsiz") || msgLow.contains("alarmsiz")
                    || ((msgLow.contains("alarmi") || msgLow.contains("alarmini")) && (msgLow.contains("kapat") || msgLow.contains("sil") || msgLow.contains("kaldir") || msgLow.contains("iptal")));
            if (wantsAlarmOff) {
                act.put("hasAlarm", false);
                act.remove("times");
            } else {
                if (fixedTs.length() == 0 && originalUserMsg != null && act.optInt("snoozeMinutes", 0) <= 0) {
                    List<String> extracted = extractTurkishTimes(originalUserMsg, Calendar.getInstance());
                    for (String hm : extracted) fixedTs.put(hm);
                }
                if (fixedTs.length() > 0) act.put("times", fixedTs);
                else act.remove("times");
            }

            // 5) Clean note/appendNote/clearNote & autoDeleteAfterMin
            if (act.has("note") && optCleanStr(act, "note").isEmpty()) act.remove("note");
            if (act.has("appendNote") && optCleanStr(act, "appendNote").isEmpty()) act.remove("appendNote");
            if ((msgLow.contains("notunu") || msgLow.contains("notu ")) && (msgLow.contains("sil") || msgLow.contains("kaldir") || msgLow.contains("temizle"))) {
                act.put("clearNote", true);
            }
            if (originalUserMsg != null) {
                int adMin = extractAutoDeleteAfterMinutes(originalUserMsg);
                if (adMin == -2) {
                    act.put("autoDelete", false);
                    act.put("autoDeleteAfterMin", -1);
                } else if (adMin >= 0) {
                    act.put("autoDelete", true);
                    act.put("autoDeleteAfterMin", adMin);
                }
            }
        } catch (Exception ignored) {}
    }

    private static String capitalizeTr(String s) {
        if (s == null || s.isEmpty()) return "";
        Locale tr = new Locale("tr", "TR");
        return s.substring(0, 1).toUpperCase(tr) + s.substring(1);
    }

    private static JSONObject parseTurkishDirectReminder(String msg) {
        return parseTurkishDirectReminder(msg, false);
    }

    private static JSONObject parseTurkishDirectReminder(String msg, boolean forceAdd) {
        try {
            String low = foldTr(msg);
            // NEVER create a new reminder when the user is asking to delete, clear, cancel, or list/tell reminders!
            if (!forceAdd && isReminderListOrQueryIntent(low)) {
                return null;
            }
            if (!forceAdd && isDeleteOrClearVerb(low) && !low.contains("ekle") && !low.contains("yerine")) {
                return null;
            }
            if (!forceAdd && (low.contains("neler var") || low.contains("goster") || low.contains("listele") || low.contains("kac tane"))) {
                return null;
            }
            Calendar cal = Calendar.getInstance();
            String repeat = "once";
            boolean hasTimeSignal = false;

            if (low.contains("her gun")) repeat = "daily";
            else if (low.contains("hafta ici")) repeat = "weekdays";
            else {
                if (extractTurkishExplicitDate(msg, cal)) {
                    hasTimeSignal = true;
                }
            }

            List<String> times = extractTurkishTimes(msg, cal);
            if (!times.isEmpty()) hasTimeSignal = true;

            boolean wantsReminder = forceAdd || hasTimeSignal || isReminderAddIntent(msg, low);
            if (!wantsReminder) return null;

            boolean wantsTimeless = low.contains("saatsiz") || low.contains("alarmsiz")
                    || low.contains("saat yok") || low.contains("alarm yok");
            if (times.isEmpty() && !wantsTimeless) {
                if (fmtDate(cal).equals(fmtDate(Calendar.getInstance()))) {
                    cal.add(Calendar.MINUTE, 15);
                    times.add(fmtHm(cal));
                } else {
                    times.add("09:00");
                }
            }

            String title = cleanPlanTitle(msg);
            if (title.isEmpty()) title = "Hatırlatma";

            JSONObject p = new JSONObject();
            p.put("title", title);
            p.put("note", "M11 ile eklendi");
            p.put("date", fmtDate(cal));
            JSONArray tArr = new JSONArray();
            for (String t : times) tArr.put(t);
            p.put("times", tArr);
            p.put("repeat", repeat);
            int adMin = extractAutoDeleteAfterMinutes(msg);
            p.put("cat", low.contains("ilac") || low.contains("acil") ? "urgent"
                    : (low.contains("ders") || low.contains("toplanti") ? "work"
                    : (low.contains("market") || low.contains("alisveris") ? "shop" : "personal")));
            p.put("sendToWatch", true);
            if (adMin >= 0) {
                p.put("autoDelete", true);
                p.put("autoDeleteAfterMin", adMin);
            }
            return p;
        } catch (Exception ignored) {
            return null;
        }
    }

    // ==================== V41 NEW COMMANDS (ISOLATED — ZERO IMPACT ON EXISTING COMMANDS) ====================
    private static JSONObject inferNewUtilityCommand(String msg, String low, JSONArray plansList) {
        try {
            if (low == null || low.isEmpty()) return null;

            // 1) Commands / Help Cheatsheet (category-specific guides fall through to M11LifeCommands!)
            boolean isCatGuide = low.contains("tum komutlar") || low.contains("butun komutlar") || low.contains("yeni komutlar")
                    || low.contains("saglik komut") || low.contains("su komut") || low.contains("finans komut")
                    || low.contains("butce komut") || low.contains("harcama komut") || low.contains("liste komut")
                    || low.contains("not komut") || low.contains("arac komut") || low.contains("donusturucu komut")
                    || low.contains("takvim komut");
            if (!isCatGuide && (low.contains("komutlar") || low.contains("neler yapabilirsin") || low.contains("ne yapabilirsin")
                    || low.contains("ozelliklerin neler") || low.equals("yardim") || low.equals("help"))) {
                return new JSONObject().put("type", "SHOW_COMMANDS_HELP");
            }

            // 2) Quick Countdown Timer / Pomodoro ("5 dk sayaç kur", "25 dakika pomodoro başlat")
            if (low.contains("sayac") || low.contains("zamanlayici") || low.contains("timer") || low.contains("pomodoro")) {
                int mins = low.contains("pomodoro") ? 25 : 5;
                Matcher mMin = Pattern.compile("\\b(\\d{1,3})\\s*(?:dk|dakika)\\b").matcher(low);
                Matcher mHr = Pattern.compile("\\b(\\d{1,2})\\s*(?:sa|saat)\\b").matcher(low);
                if (mMin.find()) mins = Integer.parseInt(mMin.group(1));
                else if (mHr.find()) mins = Integer.parseInt(mHr.group(1)) * 60;
                String lbl = low.contains("pomodoro") ? "🍅 Pomodoro" : "";
                return new JSONObject().put("type", "QUICK_TIMER").put("minutes", mins).put("label", lbl);
            }

            // 3) Duplicate / Clone Plan ("Melih'i yarına kopyala", "bugünkü planları yarına çoğalt")
            if (low.contains("kopyala") || low.contains("cogalt")) {
                JSONObject dup = new JSONObject().put("type", "DUPLICATE_PLAN");
                Calendar dCal = Calendar.getInstance();
                boolean hasDate = extractTurkishExplicitDate(msg, dCal);
                if (!hasDate) dCal.add(Calendar.DAY_OF_YEAR, 1); // Default clone destination: tomorrow
                dup.put("date", fmtDate(dCal));
                List<String> ts = extractTurkishTimes(msg, Calendar.getInstance());
                if (!ts.isEmpty()) {
                    JSONArray ta = new JSONArray();
                    for (String t : ts) ta.put(t);
                    dup.put("times", ta);
                }
                if (low.contains("bugunku") || low.contains("bugunun")) {
                    dup.put("scope", "today");
                } else {
                    JSONObject matched = findExistingPlanInMessage(msg, plansList, "");
                    if (matched != null) {
                        dup.put("scope", "match");
                        dup.put("target", matched.optString("id", matched.optString("title", "")));
                    } else if (isContextualPlanRef(low)) {
                        dup.put("scope", "last_added");
                    } else {
                        String trg = extractEditTargetPhrase(msg.replaceAll("(?i)(kopyala\\w*|çoğalt\\w*|cogalt\\w*)", " "));
                        dup.put("scope", trg.isEmpty() ? "last_added" : "match");
                        dup.put("target", trg);
                    }
                }
                return dup;
            }

            // 4) Move Overdue Plans to Today / Tomorrow ("gecikenleri bugüne taşı", "dünden kalanları yarına aktar")
            if ((low.contains("geciken") || low.contains("gecikmis") || low.contains("dunden kalan") || low.contains("suresi gecmis"))
                    && (low.contains("tasi") || low.contains("aktar") || low.contains("al") || low.contains("ertele") || low.contains("kaydir"))) {
                String targetDate = low.contains("yarin") ? "tomorrow" : "today";
                Calendar dCal = Calendar.getInstance();
                if (!low.contains("bugun") && !low.contains("yarin") && extractTurkishExplicitDate(msg, dCal)) {
                    targetDate = fmtDate(dCal);
                }
                return new JSONObject().put("type", "MOVE_OVERDUE").put("targetDate", targetDate);
            }

            // 5) Complete All Today's Plans ("bugünkü tüm planları tamamlandı yap", "bugünküler bitti")
            if ((low.contains("bugunku") || low.contains("bugunun") || low.contains("bugun"))
                    && (low.contains("tum") || low.contains("butun") || low.contains("hepsi"))
                    && (low.contains("tamamla") || low.contains("bitti") || low.contains("yapildi"))) {
                return new JSONObject().put("type", "COMPLETE_PLAN").put("scope", "today_all").put("done", true);
            }

            // 6) List Trash ("çöp kutusunda ne var", "silinen planlarımı göster")
            if ((low.contains("cop kutusu") || low.contains("silinen plan") || low.contains("silinen hatirlat"))
                    && (low.contains("ne var") || low.contains("neler") || low.contains("goster") || low.contains("listele") || low.contains("bak"))) {
                return new JSONObject().put("type", "LIST_TRASH");
            }

            // 7) Plan Stats & Productivity Report
            if (low.contains("istatistik") || low.contains("verimlilik") || low.contains("performans")
                    || low.contains("kac planim") || low.contains("kac hatirlatmam") || low.contains("kacini bitirdim")) {
                return new JSONObject().put("type", "PLAN_STATS");
            }

            // 8) Daily / Tomorrow / Weekly Briefing ("güne başla", "günlük özet", "haftalık özet", "yarınki programım")
            if (low.contains("gune basla") || low.contains("gunluk ozet") || low.contains("sabah brifing")
                    || low.contains("haftalik ozet") || low.contains("bu hafta neler") || low.contains("bu haftaki plan")
                    || low.contains("bugunku ozet") || low.contains("bugunku program") || low.contains("yarinki program")
                    || low.contains("yarin programim")) {
                String sc = (low.contains("hafta")) ? "week" : (low.contains("yarin") ? "tomorrow" : "today");
                return new JSONObject().put("type", "DAILY_BRIEFING").put("scope", sc);
            }

            // 9) Search / List Plans by keyword, date, category, or overdue ("geciken planlarım neler", "6 ocakta neler var", "planlarımda doktor ara")
            if ((low.contains("geciken") || low.contains("gecikmis") || low.contains("suresi gecmis"))
                    && (low.contains("neler") || low.contains("goster") || low.contains("listele") || low.contains("var mi") || low.contains("plan") || low.contains("hatirlat"))) {
                return new JSONObject().put("type", "SEARCH_PLANS").put("filter", "overdue").put("query", "");
            }
            if ((low.contains("planlarimda") || low.contains("hatirlatmalarimda")) && (low.contains("ara") || low.contains("bul") || low.contains("var mi"))) {
                String q = msg.replaceAll("(?i)(planlar[ıi]mda|hat[ıi]rlatmalar[ıi]mda|ara|bul|var\\s*m[ıi]|g[öo]ster|listele)", " ").replaceAll("[?!.,\"'’]+", " ").replaceAll("\\s+", " ").trim();
                return new JSONObject().put("type", "SEARCH_PLANS").put("filter", "all").put("query", q);
            }
            if (isReminderListOrQueryIntent(low)
                    || ((low.contains("neler var") || low.contains("ne planim var") || low.contains("hatirlatmalarim neler") || low.contains("planlarimi goster") || low.contains("planlarimi listele"))
                    && !low.contains("gundem") && !low.contains("haber") && !low.contains("mail"))) {
                Calendar dCal = Calendar.getInstance();
                String iso = extractTurkishExplicitDate(msg, dCal) ? fmtDate(dCal) : (low.contains("bugun") ? fmtDate(Calendar.getInstance()) : "");
                String flt = low.contains("acil") ? "urgent"
                        : (low.contains("geciken") || low.contains("gecikmis") ? "overdue"
                        : (low.contains("tamamlanmamis") || low.contains("bitmeyen") ? "pending"
                        : (low.contains("biten") || low.contains("tamamlanan") ? "done" : "all")));
                return new JSONObject().put("type", "SEARCH_PLANS").put("date", iso).put("filter", flt).put("query", "");
            }

            // 10) Live Weather ("İstanbul hava durumu", "Ankara hava nasıl", "yağmur var mı")
            // Leave city empty if user didn't name one so executeLiveWeather can apply learned city default (while explicit cities ALWAYS win)!
            if (low.contains("hava durumu") || low.contains("hava nasil") || low.contains("kac derece") || low.contains("yagmur var mi")) {
                String city = msg.replaceAll("(?i)(hava\\s*durumu|hava\\s*nas[ıi]l|ka[çc]\\s*derece|ya[ğg]mur\\s*var\\s*m[ıi]|bug[üu]n|yar[ıi]n|hafta\\s*sonu|nas[ıi]l|olacak|m[ıi]|mi|var|s[öo]yle|g[öo]ster|bak|l[üu]tfen|burada|sehrimde|[şs]ehrimde|ya[şs]ad[ıi][ğg][ıi]m\\s*yerde)", " ")
                        .replaceAll("(?i)['’]?(da|de|ta|te)\\b", "")
                        .replaceAll("[?!.,]+", " ").replaceAll("\\s+", " ").trim();
                return new JSONObject().put("type", "LIVE_WEATHER").put("city", city);
            }

            // 11) Live Finance ("dolar kaç TL", "euro ne kadar", "bitcoin kaç dolar", "gram altın")
            if ((low.contains("dolar") || low.contains("euro") || low.contains("sterlin") || low.contains("doviz")
                    || low.contains("bitcoin") || low.contains("btc") || low.contains("ethereum") || low.contains("eth")
                    || low.contains("gram altin") || low.contains("ceyrek altin") || low.contains("altin fiyati"))
                    && (low.contains("kac") || low.contains("ne kadar") || low.contains("fiyat") || low.contains("kur") || low.contains("tl") || low.contains("durum"))) {
                return new JSONObject().put("type", "LIVE_FINANCE").put("query", msg);
            }

            // 12) Quick Offline Utilities (coin flip, dice, random number, decision picker, unit conversion, math)
            if (low.contains("yazi tura")) return new JSONObject().put("type", "QUICK_UTILITY").put("kind", "coin");
            if (low.contains("zar at") || low.equals("zar")) return new JSONObject().put("type", "QUICK_UTILITY").put("kind", "dice");
            if (low.contains("rastgele sayi") || low.contains("sayi tut")) return new JSONObject().put("type", "QUICK_UTILITY").put("kind", "random");
            if (low.contains("karar ver") || low.contains("hangisini sec") || low.contains("kura cek")) return new JSONObject().put("type", "QUICK_UTILITY").put("kind", "decide");
            if (Pattern.compile("\\b\\d+(?:[.,]\\d+)?\\s*(?:km|mil|cm|inc|kg|lb|libre|derece|celsius|fahrenheit)\\s*(?:kac|nedir)").matcher(low).find()) {
                return new JSONObject().put("type", "QUICK_UTILITY").put("kind", "unit");
            }
            if (Pattern.compile("\\d+(?:[.,]\\d+)?\\s*(?:['’]?(?:nin|nin|nun|in|un)?\\s*%\\s*\\d+|\\s*[+\\-*/x×÷]\\s*\\d+)").matcher(low).find()
                    && (low.contains("kac") || low.contains("eder") || low.contains("hesapla") || low.contains("="))) {
                return new JSONObject().put("type", "QUICK_UTILITY").put("kind", "math");
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static String executeDailyBriefing(Context ctx, String scope, JSONArray plansList, JSONObject appCtx) {
        Calendar now = Calendar.getInstance();
        String todayIso = fmtDate(now);
        Calendar tom = (Calendar) now.clone();
        tom.add(Calendar.DAY_OF_YEAR, 1);
        String tomIso = fmtDate(tom);
        Calendar weekEnd = (Calendar) now.clone();
        weekEnd.add(Calendar.DAY_OF_YEAR, 7);
        String weekEndIso = fmtDate(weekEnd);

        String title = "week".equals(scope) ? "📅 7 Günlük Haftalık Özetin"
                : ("tomorrow".equals(scope) ? "🌅 Yarınki Program Özetin (" + tomIso + ")" : "☀️ Bugünün Özeti (" + todayIso + ")");
        StringBuilder sb = new StringBuilder(title).append("\n\n");

        List<String> lines = new ArrayList<>();
        int doneCnt = 0, pendingCnt = 0, overdueCnt = 0;
        if (plansList != null) {
            for (int i = 0; i < plansList.length(); i++) {
                JSONObject p = plansList.optJSONObject(i);
                if (p == null) continue;
                String pd = p.optString("date", "");
                String rep = p.optString("repeat", "once");
                boolean done = p.optBoolean("done", false);
                if (!done && "once".equals(rep) && !pd.isEmpty() && pd.compareTo(todayIso) < 0) overdueCnt++;

                boolean inScope = false;
                if ("today".equals(scope)) inScope = pd.equals(todayIso) || "daily".equals(rep);
                else if ("tomorrow".equals(scope)) inScope = pd.equals(tomIso) || "daily".equals(rep);
                else inScope = "daily".equals(rep) || (!pd.isEmpty() && pd.compareTo(todayIso) >= 0 && pd.compareTo(weekEndIso) <= 0);

                if (inScope) {
                    if (done) doneCnt++; else pendingCnt++;
                    if (lines.size() < 12) {
                        JSONArray ts = p.optJSONArray("times");
                        String tm = (ts != null && ts.length() > 0) ? ts.optString(0, "") : "Saatsiz";
                        lines.add((done ? "✅ " : "• ") + ("week".equals(scope) ? (pd + " ") : "") + tm + " — " + p.optString("title", "Hatırlatma"));
                    }
                }
            }
        }
        if (lines.isEmpty()) {
            sb.append("📋 Bu aralıkta kayıtlı planın yok — günün serbest!\n");
        } else {
            sb.append("📋 Planlar (").append(pendingCnt).append(" aktif, ").append(doneCnt).append(" tamamlandı):\n");
            for (String l : lines) sb.append(l).append("\n");
        }
        if (overdueCnt > 0) {
            sb.append("\n⚠️ Önceki günlerden geciken ").append(overdueCnt).append(" planın var (\"gecikenleri bugüne taşı\" diyebilirsin!).\n");
        }
        int unreadMails = appCtx != null ? appCtx.optInt("unreadMails", 0) : 0;
        int activeMissions = M11TrackerStore.getActiveTrackerCount(ctx);
        sb.append("\n📧 Okunmamış E-Posta: ").append(unreadMails)
                .append(" · 🎯 Aktif M11 Görevi: ").append(activeMissions)
                .append("\n⌚ ").append(buildWatchCompactText(ctx));
        return sb.toString().trim();
    }

    private static String executeSearchPlans(String query, String dateIso, String filter, JSONArray plansList) {
        if (plansList == null || plansList.length() == 0) {
            return "📋 Şu an kayıtlı hiçbir hatırlatman yok.";
        }
        String todayIso = fmtDate(Calendar.getInstance());
        String qf = foldTr(query != null ? query : "").trim();
        List<String> hits = new ArrayList<>();
        for (int i = 0; i < plansList.length(); i++) {
            JSONObject p = plansList.optJSONObject(i);
            if (p == null) continue;
            String title = p.optString("title", "");
            String note = p.optString("note", "");
            String pd = p.optString("date", "");
            String rep = p.optString("repeat", "once");
            String cat = p.optString("cat", "personal");
            boolean done = p.optBoolean("done", false);

            if (!dateIso.isEmpty() && !pd.equals(dateIso) && !"daily".equals(rep)) continue;
            if ("overdue".equals(filter) && (done || !"once".equals(rep) || pd.isEmpty() || pd.compareTo(todayIso) >= 0)) continue;
            if ("pending".equals(filter) && done) continue;
            if ("done".equals(filter) && !done) continue;
            if (("urgent".equals(filter) || "work".equals(filter) || "shop".equals(filter) || "habit".equals(filter)) && !filter.equals(cat)) continue;
            if (!qf.isEmpty() && !foldTr(title + " " + note).contains(qf)) continue;

            JSONArray ts = p.optJSONArray("times");
            String tm = (ts != null && ts.length() > 0) ? (" · " + ts.optString(0)) : " · Saatsiz";
            hits.add((done ? "✅ " : "• ") + title + " (" + pd + tm + ")");
        }
        if (hits.isEmpty()) {
            return "🔍 Aradığın kritere uyan bir hatırlatma bulunamadı.";
        }
        StringBuilder sb = new StringBuilder("🔍 ").append(hits.size()).append(" hatırlatma bulundu:\n\n");
        for (int i = 0; i < Math.min(18, hits.size()); i++) sb.append(hits.get(i)).append("\n");
        if (hits.size() > 18) sb.append("... ve +").append(hits.size() - 18).append(" kayıt daha.");
        return sb.toString().trim();
    }

    private static String executePlanStats(Context ctx, JSONArray plansList, JSONObject appCtx) {
        String todayIso = fmtDate(Calendar.getInstance());
        int total = plansList != null ? plansList.length() : 0;
        int done = 0, active = 0, overdue = 0, timed = 0, recurring = 0, todayTot = 0, todayDone = 0;
        if (plansList != null) {
            for (int i = 0; i < total; i++) {
                JSONObject p = plansList.optJSONObject(i);
                if (p == null) continue;
                boolean isDone = p.optBoolean("done", false);
                String pd = p.optString("date", "");
                String rep = p.optString("repeat", "once");
                JSONArray ts = p.optJSONArray("times");
                if (isDone) done++; else active++;
                if (ts != null && ts.length() > 0) timed++;
                if (!"once".equals(rep)) recurring++;
                if (!isDone && "once".equals(rep) && !pd.isEmpty() && pd.compareTo(todayIso) < 0) overdue++;
                if (pd.equals(todayIso) || "daily".equals(rep)) {
                    todayTot++;
                    if (isDone) todayDone++;
                }
            }
        }
        int pct = total > 0 ? Math.round((done * 100f) / total) : 0;
        int trashCnt = appCtx != null ? appCtx.optInt("trashCount", 0) : 0;
        int missions = M11TrackerStore.getActiveTrackerCount(ctx);
        return "📊 Meleven Plan İstatistiklerin:\n\n"
                + "• Toplam Plan: " + total + " (" + active + " aktif, " + done + " tamamlandı · %" + pct + ")\n"
                + "• Bugün: " + todayDone + " / " + todayTot + " tamamlandı\n"
                + "• Alarmlı: " + timed + " · Tekrarlayan Rutin: " + recurring + "\n"
                + "• Geciken: " + overdue + (overdue > 0 ? " (\"gecikenleri bugüne taşı\" diyebilirsin!)" : " 🎉") + "\n"
                + "• Aktif M11 Görevi: " + missions + " · Çöp Kutusu: " + trashCnt;
    }

    private static String executeLiveWeather(Context ctx, String rawCity) {
        try {
            String city = (rawCity != null) ? rawCity.trim() : "";
            if (city.isEmpty()) {
                String savedCity = M11TrackerStore.getMemoryValue(ctx, "city");
                city = !savedCity.isEmpty() ? savedCity : "Istanbul";
            }
            String url = "https://wttr.in/" + URLEncoder.encode(city, "UTF-8") + "?format=j1";
            JSONObject j = new JSONObject(httpGet(url, 10000));
            JSONArray curArr = j.optJSONArray("current_condition");
            JSONArray wArr = j.optJSONArray("weather");
            if (curArr == null || curArr.length() == 0) {
                return "🌤️ \"" + city + "\" için anlık hava verisi alınamadı.";
            }
            JSONObject c0 = curArr.getJSONObject(0);
            String temp = c0.optString("temp_C", "?");
            String feels = c0.optString("FeelsLikeC", temp);
            String hum = c0.optString("humidity", "?");
            String wind = c0.optString("windspeedKmph", "?");
            String desc = "";
            JSONArray wd = c0.optJSONArray("weatherDesc");
            if (wd != null && wd.length() > 0) desc = wd.getJSONObject(0).optString("value", "");

            StringBuilder sb = new StringBuilder("🌤️ " + capitalizeTr(city) + " Canlı Hava Durumu:\n\n");
            sb.append("• Şu an: ").append(temp).append("°C (Hissedilen ").append(feels).append("°C)")
                    .append(!desc.isEmpty() ? (" · " + desc) : "").append("\n");
            sb.append("• Nem: %").append(hum).append(" · Rüzgar: ").append(wind).append(" km/s\n");
            if (wArr != null && wArr.length() > 0) {
                JSONObject d0 = wArr.getJSONObject(0);
                sb.append("• Bugün: ").append(d0.optString("mintempC", "?")).append("°C / ").append(d0.optString("maxtempC", "?")).append("°C\n");
                if (wArr.length() > 1) {
                    JSONObject d1 = wArr.getJSONObject(1);
                    sb.append("• Yarın: ").append(d1.optString("mintempC", "?")).append("°C / ").append(d1.optString("maxtempC", "?")).append("°C");
                }
            }
            return sb.toString().trim();
        } catch (Exception e) {
            JSONObject fb = executeFullWebSearchWithSynthesis(ctx, rawCity + " hava durumu", rawCity + " hava durumu", -1);
            return fb.optString("summary", "⚠️ Hava durumu alınamadı.");
        }
    }

    private static String executeLiveFinance(Context ctx, String originalMsg, String query) {
        String low = foldTr(originalMsg);
        StringBuilder sb = new StringBuilder("💱 Canlı Piyasa & Döviz Özeti:\n\n");
        boolean gotAny = false;
        try {
            if (low.contains("dolar") || low.contains("euro") || low.contains("sterlin") || low.contains("doviz") || low.contains("kur") || low.contains("altin")) {
                JSONObject fx = new JSONObject(httpGet("https://open.er-api.com/v6/latest/USD", 9000));
                JSONObject rates = fx.optJSONObject("rates");
                if (rates != null && rates.has("TRY")) {
                    double usdTry = rates.optDouble("TRY", 0);
                    double eurPerUsd = rates.optDouble("EUR", 0);
                    double gbpPerUsd = rates.optDouble("GBP", 0);
                    if (usdTry > 0) {
                        sb.append(String.format(Locale.ROOT, "• 💵 1 USD (Dolar): %.2f TL\n", usdTry));
                        if (eurPerUsd > 0) sb.append(String.format(Locale.ROOT, "• 💶 1 EUR (Euro): %.2f TL\n", usdTry / eurPerUsd));
                        if (gbpPerUsd > 0) sb.append(String.format(Locale.ROOT, "• 💷 1 GBP (Sterlin): %.2f TL\n", usdTry / gbpPerUsd));
                        gotAny = true;
                    }
                }
            }
        } catch (Exception ignored) {}
        try {
            if (low.contains("bitcoin") || low.contains("btc") || low.contains("ethereum") || low.contains("eth") || low.contains("kripto")) {
                JSONObject cg = new JSONObject(httpGet("https://api.coingecko.com/api/v3/simple/price?ids=bitcoin,ethereum&vs_currencies=usd,try", 9000));
                JSONObject btc = cg.optJSONObject("bitcoin");
                JSONObject eth = cg.optJSONObject("ethereum");
                if (btc != null) {
                    sb.append(String.format(Locale.ROOT, "• ₿ Bitcoin (BTC): $%,.0f (%,.0f TL)\n", btc.optDouble("usd", 0), btc.optDouble("try", 0)));
                    gotAny = true;
                }
                if (eth != null) {
                    sb.append(String.format(Locale.ROOT, "• Ξ Ethereum (ETH): $%,.0f (%,.0f TL)\n", eth.optDouble("usd", 0), eth.optDouble("try", 0)));
                    gotAny = true;
                }
            }
        } catch (Exception ignored) {}
        if (!gotAny || low.contains("altin")) {
            JSONObject wb = executeFullWebSearchWithSynthesis(ctx, originalMsg, originalMsg, -1);
            String wSum = wb.optString("summary", "").trim();
            if (!wSum.isEmpty()) {
                if (gotAny) sb.append("\n").append(wSum);
                else return wSum;
            }
        }
        return gotAny ? sb.toString().trim() : "⚠️ Canlı kur verisi şu an alınamadı.";
    }

    private static JSONObject buildQuickTimerPlan(int minutes, String label) {
        try {
            Calendar cal = Calendar.getInstance();
            cal.add(Calendar.MINUTE, Math.max(1, minutes));
            String title = (label != null && !label.isEmpty())
                    ? (label + " (" + minutes + " dk)")
                    : ("⏱️ " + minutes + " dk Zamanlayıcı");
            JSONObject p = new JSONObject();
            p.put("title", title);
            p.put("note", "M11 Hızlı Zamanlayıcı · Süresi geçince otomatik silinir");
            p.put("date", fmtDate(cal));
            p.put("times", new JSONArray().put(fmtHm(cal)));
            p.put("repeat", "once");
            p.put("cat", "urgent");
            p.put("tone", "urgent");
            p.put("sendToWatch", true);
            p.put("autoDelete", true);
            p.put("autoDeleteAfterMin", 0);
            return p;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String executeQuickUtility(String msg, String kind) {
        String low = foldTr(msg);
        if ("coin".equals(kind) || low.contains("yazi tura")) {
            return Math.random() < 0.5 ? "🪙 Yazı tura sonucu: **YAZI**!" : "🪙 Yazı tura sonucu: **TURA**!";
        }
        if ("dice".equals(kind) || low.contains("zar")) {
            boolean two = low.contains("2 zar") || low.contains("iki zar") || low.contains("cift");
            int d1 = 1 + (int) (Math.random() * 6);
            if (two) {
                int d2 = 1 + (int) (Math.random() * 6);
                return "🎲 Çift zar attım: **" + d1 + " + " + d2 + "** (Toplam: " + (d1 + d2) + ")";
            }
            return "🎲 Zar attım: **" + d1 + "** geldi!";
        }
        if ("random".equals(kind) || low.contains("rastgele")) {
            Matcher m = Pattern.compile("(\\d{1,7})\\D+(\\d{1,7})").matcher(low);
            int lo = 1, hi = 100;
            if (m.find()) {
                int a = Integer.parseInt(m.group(1)), b = Integer.parseInt(m.group(2));
                lo = Math.min(a, b); hi = Math.max(a, b);
            }
            int pick = lo + (int) (Math.random() * (hi - lo + 1));
            return "🎰 " + lo + "–" + hi + " arasından rastgele seçtim: **" + pick + "**!";
        }
        if ("decide".equals(kind) || low.contains("karar ver") || low.contains("hangisini") || low.contains("kura")) {
            String cleaned = msg.replaceAll("(?i)(karar\\s*ver|hangisini\\s*se[çc]\\w*|kura\\s*[çc]ek|sence|aras[ıi]ndan|se[çc]|l[üu]tfen|[?])", " ").trim();
            String[] parts = cleaned.split("(?i)\\s+(?:m[ıiuü]|veya|ya\\s*da|yoksa|,)\\s+");
            List<String> opts = new ArrayList<>();
            for (String p : parts) {
                String c = p.replaceAll("(?i)\\b(m[ıiuü]|se[çc]\\w*|olsun)\\b", "").trim();
                if (c.length() >= 2) opts.add(capitalizeTr(c));
            }
            if (opts.size() >= 2) {
                String win = opts.get((int) (Math.random() * opts.size()));
                return "🎯 Kararımı verdim: **" + win + "**! (Seçenekler: " + String.join(" / ", opts) + ")";
            }
            return "🎯 Seçenekleri yaz (örn: \"Pizza mı burger mi karar ver\"), hemen seçeyim!";
        }
        if ("unit".equals(kind)) {
            Matcher m = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*(km|mil|cm|inc|kg|lb|libre|derece|celsius|fahrenheit)").matcher(low);
            if (m.find()) {
                double v = Double.parseDouble(m.group(1).replace(',', '.'));
                String u = m.group(2);
                if ("km".equals(u)) return String.format(Locale.ROOT, "📐 %.2f km = **%.2f mil**", v, v * 0.621371);
                if ("mil".equals(u)) return String.format(Locale.ROOT, "📐 %.2f mil = **%.2f km**", v, v * 1.60934);
                if ("cm".equals(u)) return String.format(Locale.ROOT, "📐 %.2f cm = **%.2f inç**", v, v / 2.54);
                if ("inc".equals(u)) return String.format(Locale.ROOT, "📐 %.2f inç = **%.2f cm**", v, v * 2.54);
                if ("kg".equals(u)) return String.format(Locale.ROOT, "📐 %.2f kg = **%.2f libre (lb)**", v, v * 2.20462);
                if ("lb".equals(u) || "libre".equals(u)) return String.format(Locale.ROOT, "📐 %.2f lb = **%.2f kg**", v, v * 0.453592);
                if ("derece".equals(u) || "celsius".equals(u)) return String.format(Locale.ROOT, "📐 %.1f °C = **%.1f °F**", v, (v * 9.0 / 5.0) + 32.0);
                if ("fahrenheit".equals(u)) return String.format(Locale.ROOT, "📐 %.1f °F = **%.1f °C**", v, (v - 32.0) * 5.0 / 9.0);
            }
        }
        if ("math".equals(kind)) {
            Matcher mPct = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*(?:['’]?(?:nin|nun|in|un))?\\s*%\\s*(\\d+(?:[.,]\\d+)?)").matcher(low);
            if (mPct.find()) {
                double base = Double.parseDouble(mPct.group(1).replace(',', '.'));
                double pct = Double.parseDouble(mPct.group(2).replace(',', '.'));
                double res = base * pct / 100.0;
                return String.format(Locale.ROOT, "🧮 %s sayısının %%%s'i = **%.2f**", mPct.group(1), mPct.group(2), res);
            }
            Matcher mOp = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*([+\\-*/x×÷])\\s*(\\d+(?:[.,]\\d+)?)").matcher(low);
            if (mOp.find()) {
                double a = Double.parseDouble(mOp.group(1).replace(',', '.'));
                String op = mOp.group(2);
                double b = Double.parseDouble(mOp.group(3).replace(',', '.'));
                double res = "+".equals(op) ? (a + b) : ("-".equals(op) ? (a - b) : (("/".equals(op) || "÷".equals(op)) ? (b != 0 ? a / b : 0) : (a * b)));
                return String.format(Locale.ROOT, "🧮 %s %s %s = **%s**", mOp.group(1), op, mOp.group(3),
                        (res == Math.floor(res) ? String.valueOf((long) res) : String.format(Locale.ROOT, "%.2f", res)));
            }
        }
        return "";
    }

    private static String buildCommandsHelpText() {
        return "✨ M11 AI Komut Rehberi:\n\n"
                + "📌 Plan & Hatırlatma:\n"
                + "• \"Hatırlatma ekle\" / \"Yarın akşam 8 toplantı, 2 saat sonra sil\"\n"
                + "• \"Melih'in saatini 18 yap\" / \"Adını Ahmet yap\" / \"10 Ocak'a al\"\n"
                + "• \"Tüm hatırlatmaları süresi geçince sil\" (Toplu düzenleme!)\n"
                + "• \"Melih'i yarına kopyala\" / \"Gecikenleri bugüne taşı\"\n"
                + "• \"6 Ocak'taki hatırlatmaları sil\" / \"Geri al\" / \"Çöp kutusunda ne var?\"\n\n"
                + "📊 Özet, Arama & Zamanlayıcı:\n"
                + "• \"Güne başla\" / \"Haftalık özet\" / \"İstatistiklerimi göster\"\n"
                + "• \"Planlarımda doktor ara\" / \"Geciken planlarım neler?\"\n"
                + "• \"5 dk sayaç kur\" / \"Pomodoro başlat\"\n\n"
                + "🎯 Otonom Görevler, X (Twitter) & E-Posta:\n"
                + "• \"Bugün X'de gündem ne?\" / \"Benim X hesabımdaki gelişmeler neler?\"\n"
                + "• \"@elonmusk X hesabında ne var?\" / \"@Besiktas X hesabını takip et\"\n"
                + "• \"Önemli e-postaları takip et\" / \"Trendyol'dan mail gelince bildir\"\n"
                + "• \"Beşiktaş maçlarını takip et\" (veya \"sadece lig / sadece Avrupa\")\n"
                + "• \"Daha 17 YouTube kanalı yeni video atınca bildir\" / \"Gündemde ne var?\"\n\n"
                + "🧠 Kişisel Hafıza & Öğrenme:\n"
                + "• \"Benim X hesabım @kullanici\" / \"Şehrim İzmir\" / \"Tuttuğum takım Beşiktaş\"\n"
                + "• \"Bunu öğren: araba plakam 34 ABC 123\" / \"Doğum günüm 15 Mayıs\"\n"
                + "• \"Hafızanda neler var?\" / \"Araba plakam neydi?\" / \"X hesabımı unut\"\n\n"
                + "🌐 Canlı Bilgi & Hızlı Araçlar:\n"
                + "• \"Hava durumu\" (veya \"Ankara hava durumu\") / \"Dolar, Euro, Bitcoin kaç TL?\"\n"
                + "• \"1250'nin %18'i kaç?\" / \"5 km kaç mil?\" / \"Yazı tura\" / \"Zar at\" / \"Pizza mı burger mi karar ver\"\n\n"
                + "🚀 +115 Günlük Hayat Komutu: \"tüm komutları göster\", \"sağlık komutları\", \"finans komutları\", \"liste komutları\", \"araç komutları\" veya \"yaşam özetim\"!";
    }

    // ==================== V43: PERSONAL MEMORY (LEARN & RECALL) & LIVE X (TWITTER) ENGINE ====================
    private static final Map<String, JSONObject> X_PROFILE_CACHE = new HashMap<>();
    private static final Map<String, Long> X_PROFILE_CACHE_TS = new HashMap<>();
    private static final Map<String, String> KNOWN_TR_X_HANDLES = new HashMap<>();
    static {
        KNOWN_TR_X_HANDLES.put("besiktas", "Besiktas");
        KNOWN_TR_X_HANDLES.put("bjk", "Besiktas");
        KNOWN_TR_X_HANDLES.put("galatasaray", "GalatasaraySK");
        KNOWN_TR_X_HANDLES.put("gs", "GalatasaraySK");
        KNOWN_TR_X_HANDLES.put("fenerbahce", "Fenerbahce");
        KNOWN_TR_X_HANDLES.put("fb", "Fenerbahce");
        KNOWN_TR_X_HANDLES.put("trabzonspor", "Trabzonspor");
        KNOWN_TR_X_HANDLES.put("elon musk", "elonmusk");
        KNOWN_TR_X_HANDLES.put("elonmusk", "elonmusk");
        KNOWN_TR_X_HANDLES.put("baris ozcan", "BarisOzcan");
        KNOWN_TR_X_HANDLES.put("barisozcan", "BarisOzcan");
        KNOWN_TR_X_HANDLES.put("tff", "TFF_Org");
        KNOWN_TR_X_HANDLES.put("trt spor", "trtspor");
        KNOWN_TR_X_HANDLES.put("ntv spor", "ntvspor");
        KNOWN_TR_X_HANDLES.put("aa", "anadoluajansi");
        KNOWN_TR_X_HANDLES.put("anadolu ajansi", "anadoluajansi");
    }

    private static final Pattern X_CHECK_VERB_PAT = Pattern.compile(
            "(?:^|[^a-z])(kont[ro]{1,3}l\\w*|kntrol\\w*|konrol\\w*|kontrl\\w*|incele\\w*|tara\\w*|bak\\w*|oku\\w*|goster\\w*|listele\\w*|durum\\w*|bildirim\\w*|gelisme\\w*|paylas\\w*|gonderi\\w*|tweet\\w*|twit\\w*)");

    private static boolean mentionsXPlatform(String low) {
        if (low == null || low.isEmpty()) return false;
        if (low.contains("twitter") || low.contains("tweet") || low.contains("twit") || low.contains("x.com")) {
            return true;
        }
        if (Pattern.compile("\\d\\s*x\\s*\\d").matcher(low).find()) return false;
        boolean hasStandaloneX = Pattern.compile("(?:^|\\s)x(?:['’]?(?:de|da|te|ta|deki|daki|teki|taki|den|dan|in|im|imi|i|e|a))?(?=$|\\s|[?!.,:;])").matcher(low).find();
        if (!hasStandaloneX) return false;
        return low.contains("hesap") || low.contains("hesab") || low.contains("gundem") || low.contains("trend")
                || low.contains("profil") || low.contains("paylas") || low.contains("gonderi") || low.contains("gelisme")
                || low.contains("takip") || low.contains("kullanici") || low.contains("bildirim") || low.contains("konusul")
                || low.contains("ne var") || low.contains("neler") || low.contains("akis") || low.contains("sayfa")
                || low.contains("@") || low.contains("ogren") || low.contains("kaydet") || low.contains("degistir")
                || low.contains("unut") || low.contains("sil") || X_CHECK_VERB_PAT.matcher(low).find();
    }

    private static boolean isMemoryDeleteIntent(String low) {
        if (low == null || low.isEmpty()) return false;
        boolean hasMemWord = low.contains("hafiza") || low.contains("ogrendik") || low.contains("ogrettik") || low.contains("kaydettik");
        if (hasMemWord && (isDeleteOrClearVerb(low) || (low.contains("unut") && !low.contains("unutma")))) {
            return true;
        }
        if (low.contains("unut") && !low.contains("unutma") && !low.contains("hatirlat") && !low.contains("plan")) {
            return mentionsXPlatform(low) || low.contains("sehrim") || low.contains("takimim") || low.contains("plakam")
                    || low.contains("dogum gunum") || low.contains("adim") || low.contains("kanal") || low.contains("instagram")
                    || low.contains("bilgi") || low.contains("hepsi") || low.contains("her sey");
        }
        return false;
    }

    private static boolean isMemorySaveOrQueryCue(String low) {
        if (low == null || low.isEmpty()) return false;
        if (low.contains("hatirlat") || low.contains("hatilr") || low.contains("alarm") || low.contains("plan")) {
            return false;
        }
        if (low.contains("hafiza") || low.contains("bunu ogren") || low.contains("sunu ogren") || low.contains("ogren:")
                || low.contains("aklinda tut") || low.contains("aklina yaz") || low.contains("benim hakkimda")
                || low.contains("ogrendiklerini") || low.contains("ogrettiklerimi") || low.contains("kaydettiklerimi")
                || low.contains("kaydettigim seyler") || low.contains("neleri kaydettin") || low.contains("neler ogrendin")
                || low.contains("bunu kaydet") || low.contains("sunu kaydet")) {
            return true;
        }
        return Pattern.compile("\\b(?:(?:benim\\s+)?(?:x|twitter)\\s+(?:hesabim|kullanici\\s*adim|profilim)|tuttugum\\s+takim|takimim\\b|yasadigim\\s+sehir|sehrim\\b|youtube\\s+kanalim|instagram\\s+hesabim|araba\\s+plakam|plakam\\b|dogum\\s+gunum|annemin\\s+adi|babamin\\s+adi|ev\\s+adresim|wifi\\s+sifrem|en\\s+sevdigim\\s+\\w+|favori\\s+\\w+)").matcher(low).find();
    }

    private static String cleanMemoryValue(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        s = s.replaceAll("(?i)^\\s*(?:budur|[şs]udur|sudur|[şs]unudur|sunudur|[şs]u|su|olarak|[:=\\-–—]+)\\s*", "");
        s = s.replaceAll("(?i)\\s+(?:bunu\\s+[öo][ğg]ren\\w*|[şs]unu\\s+[öo][ğg]ren\\w*|[öo][ğg]ren\\w*|bunu\\s+kaydet\\w*|[şs]unu\\s+kaydet\\w*|kaydet\\w*|akl[ıi]nda\\s+tut\\w*|haf[ıi]zana\\s+(?:kaydet\\w*|al\\w*|yaz\\w*)|unutma\\w*|olarak\\s+de[ğg]i[şs]tir\\w*|olarak\\s+g[üu]ncelle\\w*|olarak\\s+kaydet\\w*|olsun|yap\\w*|tamam\\s*m[ıi]|tmm\\s*m[ıi])\\s*$", "");
        s = s.replaceAll("(?i)(?:['’](?:d[ıiuü]r|t[ıiuü]r))\\s*$", "");
        s = s.replaceAll("(?i)\\s+(?:d[ıiuü]r|t[ıiuü]r)\\s*$", "");
        s = s.replaceAll("^[\"'“”‘’]+|[\"'“”‘’?!.,]+$", "").trim();
        return s;
    }

    private static String cleanXHandleToken(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        s = s.replaceAll("(?i)^https?://(?:www\\.)?(?:x\\.com|twitter\\.com)/", "");
        s = s.replaceAll("[/?#].*$", "");
        s = s.replaceAll("^@+", "");
        s = s.replaceAll("(?i)['’](?:[ıiuü]n|n[ıiuü]n|d[ae]|t[ae]|y[ae]|[ae]|[ıiuü]|d[ıiuü]r|t[ıiuü]r)$", "");
        s = s.replaceAll("[^A-Za-z0-9_]", "");
        if (s.isEmpty() || s.length() > 20) return "";
        String f = foldTr(s);
        if (f.equals("x") || f.equals("twitter") || f.equals("ne") || f.equals("nedir") || f.equals("neydi")
                || f.equals("neler") || f.equals("nasil") || f.equals("var") || f.equals("yok")
                || f.equals("hesap") || f.equals("hesabi") || f.equals("hesabim") || f.equals("hesabimi")
                || f.equals("hesabima") || f.equals("hesabimda") || f.equals("hesabimdaki") || f.equals("profilim")
                || f.equals("gundem") || f.equals("gelisme") || f.equals("gelismeler") || f.equals("benim")
                || f.equals("sunudur") || f.equals("sudur") || f.equals("budur") || f.equals("takip")
                || f.equals("kontrol") || f.equals("kontorol") || f.equals("kontrl") || f.equals("kntrol")
                || f.equals("konrol") || f.equals("bak") || f.equals("baksana") || f.equals("bakalim")
                || f.equals("incele") || f.equals("tara") || f.equals("oku") || f.equals("goster")
                || f.equals("soyle") || f.equals("ac") || f.equals("et") || f.equals("yap") || f.equals("eder")
                || f.equals("misin") || f.equals("musun") || f.equals("simdi") || f.equals("bugun")
                || f.equals("yeni") || f.equals("son") || f.equals("durum") || f.equals("bildirim")
                || f.equals("bildirimler") || f.equals("paylasim") || f.equals("paylasimlar")
                || f.equals("degistir") || f.equals("guncelle") || f.equals("sil") || f.equals("unut")) {
            return "";
        }
        return s;
    }

    private static String extractExplicitXHandleFromMsg(String msg) {
        if (msg == null || msg.trim().isEmpty()) return "";
        // 1) Explicit @handle ALWAYS wins!
        Matcher mAt = Pattern.compile("@([A-Za-z0-9_]{1,20})").matcher(msg);
        if (mAt.find()) {
            String h = cleanXHandleToken(mAt.group(1));
            if (!h.isEmpty()) return h;
        }
        // 2) Explicit x.com/handle or twitter.com/handle URL
        Matcher mUrl = Pattern.compile("(?i)(?:x\\.com|twitter\\.com)/([A-Za-z0-9_]{1,20})").matcher(msg);
        if (mUrl.find()) {
            String h = cleanXHandleToken(mUrl.group(1));
            if (!h.isEmpty() && !h.equalsIgnoreCase("search") && !h.equalsIgnoreCase("home") && !h.equalsIgnoreCase("explore")) {
                return h;
            }
        }
        // 3) Check known Turkish names/teams explicitly mentioned with X/Twitter ("Beşiktaş X hesabında ne var", "Elon Musk Twitter son paylaşımları")
        String low = foldTr(msg);
        for (Map.Entry<String, String> e : KNOWN_TR_X_HANDLES.entrySet()) {
            if (Pattern.compile("(?:^|\\s)" + Pattern.quote(e.getKey()) + "(?:['’a-z]*)(?=$|\\s|[?!.,])").matcher(low).find()) {
                return e.getValue();
            }
        }
        // 4) Strip all X/Twitter & Turkish query/control boilerplate (including typos like kontorol!); if a distinct target account remains, return it!
        String rem = msg
                .replaceAll("(?i)\\b(?:benim|bana|bizim|kendi|bug[üu]n|d[üu]n|[şs]u\\s*an|simdi|[şs]imdi|hemen|hadi|yeni|son|en\\s+son|t[üu]m|b[üu]t[üu]n|l[üu]tfen|acaba|bir|bide|bi|aslan|kanka|dostum)\\b", " ")
                .replaceAll("(?i)\\b(?:x|twitter)(?:['’]?(?:de|da|te|ta|deki|daki|teki|taki|den|dan|in|im|imi|i|e|a))?\\b", " ")
                .replaceAll("(?i)\\b(?:hesab[ıi]mdaki|hesab[ıi]mda|hesab[ıi]m[ıi]n|hesab[ıi]m[ıi]|hesab[ıi]ma|hesab[ıi]m|hesab[ıi]ndaki|hesab[ıi]nda|hesab[ıi]n[ıi]n|hesab[ıi]n[ıi]|hesab[ıi]na|hesab[ıi]|hesap\\w*|profil\\w*|sayfa\\w*|geli[şs]me\\w*|payla[şs][ıi]m\\w*|g[öo]nderi\\w*|tweet\\w*|twit\\w*|haber\\w*|g[üu]ndem\\w*|bildirim\\w*|durum\\w*|ak[ıi][şs]\\w*|kullan[ıi]c[ıi]\\s*ad[ıi]\\w*)\\b", " ")
                .replaceAll("(?i)\\b(?:neler\\w*|ne\\s+var|ne\\s+yok|ne\\s+payla[şs]\\w*|ne\\s+yaz\\w*|ne\\s+oldu|nedir|neydi|ne|nas[ıi]l|var\\s*m[ıi]|kont[ro]{1,3}l\\w*|kntrol\\w*|konrol\\w*|kontrl\\w*|incele\\w*|tara\\w*|bakal[ıi]m|baksana|bak\\w*|g[öo]ster\\w*|s[öo]yle\\w*|oku\\w*|a[çc]\\w*|listele\\w*|anlat\\w*|[öo]zetle\\w*|takip\\s*et\\w*|takip|bildir\\w*|haber\\s*ver\\w*|ekle\\w*|getir\\w*|bul\\w*|ara\\w*|at[ıi]nca|att[ıi][ğg][ıi]|et\\b|etsene|eder\\s*misin|edebilir\\s*misin|misin|musun|m[ıi]s[ıi]n|olur\\s*mu)\\b", " ")
                .replaceAll("(?i)['’](?:n[ıiuü]n|[ıiuü]n|d[ae]|t[ae]|y[ae]|daki|deki|taki|teki)\\b", "")
                .replaceAll("[?!.,;:\"'“”‘’]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
        String remLow = foldTr(rem);
        if (remLow.length() >= 2
                && !remLow.equals("de") && !remLow.equals("da") && !remLow.equals("te") && !remLow.equals("ta")
                && !remLow.equals("ki") && !remLow.equals("mi") && !remLow.equals("mu")
                && !remLow.equals("et") && !remLow.equals("yap") && !remLow.equals("ol")
                && !remLow.equals("oldu") && !remLow.equals("olmus") && !remLow.equals("yapmis")
                && !remLow.equals("icin") && !remLow.equals("gorev") && !remLow.equals("gorevi")
                && !remLow.equals("ve") && !remLow.equals("ya")) {
            return rem;
        }
        return "";
    }

    private static boolean prevTurnMentionedX(JSONArray history) {
        if (history == null || history.length() == 0) return false;
        int start = Math.max(0, history.length() - 3);
        for (int i = history.length() - 1; i >= start; i--) {
            JSONObject h = history.optJSONObject(i);
            if (h == null) continue;
            String t = foldTr(h.optString("text", ""));
            if (t.contains("x hesab") || t.contains("x (twitter)") || t.contains("x.com/") || t.contains("twitter") || t.contains("x profil")) {
                return true;
            }
        }
        return false;
    }

    private static JSONObject inferMemoryOrXCommand(Context ctx, String msg, String low, JSONArray history) {
        try {
            if (low == null || low.isEmpty()) return null;
            boolean hasRemNoun = Pattern.compile("(?:^|[^a-z])(hat[ilr]{1,5}at\\w*|alarm\\w*|plan\\w*)").matcher(low).find();

            // 1) DELETE MEMORY ("hafızayı temizle", "X hesabımı unut", "araba plakamı hafızadan sil")
            if (isMemoryDeleteIntent(low)) {
                boolean isAll = low.contains("tum") || low.contains("butun") || low.contains("hepsi")
                        || low.contains("her sey") || low.contains("hafizayi temizle") || low.contains("hafizami temizle")
                        || low.contains("hafizayi sil") || low.contains("ogrendiklerini unut") || low.contains("ogrendiklerini sil");
                if (isAll) {
                    return new JSONObject().put("type", "DELETE_MEMORY").put("scope", "all").put("query", "");
                }
                if (mentionsXPlatform(low)) {
                    return new JSONObject().put("type", "DELETE_MEMORY").put("scope", "match").put("query", "x_handle");
                }
                String q = msg.replaceAll("(?i)(haf[ıi]za\\w*|akl[ıi]ndan|[öo][ğg]rendi[ğg]in\\w*|kaydetti[ğg]in\\w*|benim|sil\\w*|temizle\\w*|kald[ıi]r\\w*|unut\\w*|l[üu]tfen)", " ")
                        .replaceAll("[?!.,\"'’]+", " ").replaceAll("\\s+", " ").trim();
                return new JSONObject().put("type", "DELETE_MEMORY").put("scope", "match").put("query", q);
            }

            // 2) SAVE / LEARN MEMORY (only when NOT a reminder/alarm/plan command)
            boolean hasCheckOrInspectVerb = X_CHECK_VERB_PAT.matcher(low).find();
            boolean hasQuestionCue = low.contains("?") || low.contains("nedir") || low.contains("neydi")
                    || low.contains("neler") || low.contains("ne var") || low.contains("var mi")
                    || low.contains("ne zaman") || low.contains("gelisme") || low.contains("gundem")
                    || low.contains("kontrol") || low.contains("listele") || low.contains("goster")
                    || hasCheckOrInspectVerb
                    || Pattern.compile("(?:^|\\s)(?:ne|kac|kim|nerede|neresi|hangi)(?=$|\\s|[?!.,])").matcher(low).find();
            boolean hasExplicitLearnVerb = low.contains("ogren") || low.contains("hafiza")
                    || low.contains("aklinda tut") || low.contains("aklina yaz")
                    || low.contains("bunu kaydet") || low.contains("sunu kaydet") || low.contains("kaydet:");
            boolean hasExplicitUpdateVerb = hasExplicitLearnVerb || low.contains("degistir") || low.contains("guncelle")
                    || low.contains("olarak") || low.contains("yap") || low.contains("olsun")
                    || low.contains("budur") || low.contains("sudur") || low.contains("sunudur") || msg.contains("@");

            if (!hasRemNoun && !mentionsEmailIntent(low)) {
                // 2a) Teach / update X (Twitter) handle — NEVER trigger on "x hesabımı kontorol et / bak / incele"!
                boolean isAccusativeXAccount = low.contains("hesabimi") || low.contains("hesabima") || low.contains("profilimi") || low.contains("profilime");
                if (mentionsXPlatform(low) && (!hasQuestionCue || hasExplicitLearnVerb)
                        && (!isAccusativeXAccount || hasExplicitUpdateVerb)
                        && !hasCheckOrInspectVerb
                        && !low.contains("takip") && !low.contains("gundem") && !low.contains("gelisme")) {
                    Matcher mX = Pattern.compile("(?i)(?:benim\\s+)?(?:x|twitter)\\s+(?:hesab[ıi]m[ıi]?|kullan[ıi]c[ıi]\\s*ad[ıi]m[ıi]?|profilim[ıi]?|hesab[ıi])\\s*(?:(?:budur|[şs]udur|sudur|[şs]unudur|sunudur|[şs]u|su|olarak)\\s*)?(?:[:=\\-–—]\\s*)?@?([A-Za-z0-9_\\.]{1,30})").matcher(msg);
                    if (mX.find()) {
                        String handle = cleanXHandleToken(mX.group(1));
                        if (!handle.isEmpty()) {
                            return new JSONObject()
                                    .put("type", "SAVE_MEMORY")
                                    .put("key", "x_handle")
                                    .put("label", "X Hesabım")
                                    .put("value", "@" + handle)
                                    .put("category", "account");
                        }
                    }
                    // Also support reversed order: "@melih11 benim x hesabım"
                    Matcher mXRev = Pattern.compile("(?i)@([A-Za-z0-9_]{1,20})\\s+(?:benim\\s+)?(?:x|twitter)\\s+(?:hesab[ıi]m|kullan[ıi]c[ıi]\\s*ad[ıi]m)").matcher(msg);
                    if (mXRev.find()) {
                        String handle = cleanXHandleToken(mXRev.group(1));
                        if (!handle.isEmpty()) {
                            return new JSONObject()
                                    .put("type", "SAVE_MEMORY")
                                    .put("key", "x_handle")
                                    .put("label", "X Hesabım")
                                    .put("value", "@" + handle)
                                    .put("category", "account");
                        }
                    }
                }

                // 2b) Teach favorite team ("tuttuğum takım Beşiktaş", "takımım Galatasaray", "Beşiktaşlıyım")
                if ((!hasQuestionCue || hasExplicitLearnVerb) && !low.contains("mac") && !low.contains("fikstur") && !low.contains("takip")) {
                    Matcher mTm = Pattern.compile("(?i)(?:benim\\s+)?(?:tuttu[ğg]um\\s+tak[ıi]m|favori\\s+tak[ıi]m[ıi]m|tak[ıi]m[ıi]m)\\s*[:=]?\\s*(.+)").matcher(msg);
                    if (mTm.find()) {
                        String v = cleanMemoryValue(mTm.group(1));
                        if (!v.isEmpty() && v.length() <= 45) {
                            return new JSONObject().put("type", "SAVE_MEMORY").put("key", "favorite_team").put("label", "Tuttuğum Takım").put("value", capitalizeTr(v)).put("category", "preference");
                        }
                    }
                    if (low.matches("^(?:ben\\s+)?(?:besiktasliyim|galatasarayliyim|fenerbahceliyim|trabzonsporluyum)(?:\\s+bunu\\s+ogren)?[!.,\\s]*$")) {
                        String teamVal = low.contains("besiktas") ? "Beşiktaş" : (low.contains("galatasaray") ? "Galatasaray" : (low.contains("fenerbahce") ? "Fenerbahçe" : "Trabzonspor"));
                        return new JSONObject().put("type", "SAVE_MEMORY").put("key", "favorite_team").put("label", "Tuttuğum Takım").put("value", teamVal).put("category", "preference");
                    }
                }

                // 2c) Teach city ("yaşadığım şehir İzmir", "şehrim Ankara", "İstanbul'da yaşıyorum")
                if ((!hasQuestionCue || hasExplicitLearnVerb) && !low.contains("hava")) {
                    Matcher mCity = Pattern.compile("(?i)(?:benim\\s+)?(?:ya[şs]ad[ıi][ğg][ıi]m\\s+[şs]ehir|[şs]ehrim|memleketim)\\s*[:=]?\\s*(.+)").matcher(msg);
                    if (mCity.find()) {
                        String v = cleanMemoryValue(mCity.group(1));
                        if (!v.isEmpty() && v.length() <= 35) {
                            return new JSONObject().put("type", "SAVE_MEMORY").put("key", "city").put("label", "Şehrim").put("value", capitalizeTr(v)).put("category", "preference");
                        }
                    }
                    Matcher mLive = Pattern.compile("(?i)^(?:ben\\s+)?([A-Za-zÇĞİÖŞÜçğıöşü]{3,22})['’]?(?:da|de|ta|te)\\s+ya[şs][ıi]yorum\\b").matcher(msg.trim());
                    if (mLive.find()) {
                        String v = cleanMemoryValue(mLive.group(1));
                        if (!v.isEmpty()) {
                            return new JSONObject().put("type", "SAVE_MEMORY").put("key", "city").put("label", "Şehrim").put("value", capitalizeTr(v)).put("category", "preference");
                        }
                    }
                }

                // 2d) Teach YouTube / Instagram / Name / Birthday
                if (!hasQuestionCue || hasExplicitLearnVerb) {
                    Matcher mYt = Pattern.compile("(?i)(?:benim\\s+)?youtube\\s+kanal[ıi]m\\s*[:=]?\\s*(.+)").matcher(msg);
                    if (mYt.find() && !low.contains("takip") && !low.contains("bildir")) {
                        String v = cleanMemoryValue(mYt.group(1));
                        if (!v.isEmpty()) return new JSONObject().put("type", "SAVE_MEMORY").put("key", "youtube_channel").put("label", "YouTube Kanalım").put("value", v).put("category", "account");
                    }
                    Matcher mIg = Pattern.compile("(?i)(?:benim\\s+)?instagram\\s*(?:hesab[ıi]m|kullan[ıi]c[ıi]\\s*ad[ıi]m)?\\s*[:=]?\\s*@?([A-Za-z0-9_.]{2,30})").matcher(msg);
                    if (mIg.find() && (low.contains("hesabim") || low.contains("benim instagram") || hasExplicitLearnVerb)) {
                        String v = cleanMemoryValue(mIg.group(1)).replaceAll("^@+", "");
                        if (!v.isEmpty()) return new JSONObject().put("type", "SAVE_MEMORY").put("key", "instagram_handle").put("label", "Instagram Hesabım").put("value", "@" + v).put("category", "account");
                    }
                    Matcher mName = Pattern.compile("(?i)^(?:benim\\s+)?ad[ıi]m\\s*[:=]?\\s*([A-Za-zÇĞİÖŞÜçğıöşü\\s]{2,35})$").matcher(cleanMemoryValue(msg));
                    if (mName.find()) {
                        String v = cleanMemoryValue(mName.group(1));
                        if (!v.isEmpty()) return new JSONObject().put("type", "SAVE_MEMORY").put("key", "name").put("label", "Adım").put("value", capitalizeTr(v)).put("category", "fact");
                    }
                    Matcher mBday = Pattern.compile("(?i)(?:benim\\s+)?do[ğg]um\\s+g[üu]n[üu]m\\s*[:=]?\\s*(.+)").matcher(msg);
                    if (mBday.find()) {
                        String v = cleanMemoryValue(mBday.group(1));
                        if (!v.isEmpty()) return new JSONObject().put("type", "SAVE_MEMORY").put("key", "birthday").put("label", "Doğum Günüm").put("value", v).put("category", "fact");
                    }
                }

                // 2e) Explicit general teaching ("bunu öğren: ...", "şunu kaydet: ...", "hafızana kaydet ...", "bunu aklında tut ...")
                if (hasExplicitLearnVerb && !low.contains("neler") && !low.contains("goster") && !low.contains("soyle") && !low.contains("listele") && !low.contains("nedir")) {
                    String payload = msg
                            .replaceAll("(?i)^\\s*(?:l[üu]tfen\\s+)?(?:m11\\s+)?(?:bunu|[şs]unu|sunu)?\\s*(?:haf[ıi]zana\\s+(?:kaydet\\w*|al\\w*|yaz\\w*)|akl[ıi]nda\\s+tut\\w*|akl[ıi]na\\s+yaz\\w*|[öo][ğg]ren\\w*|kaydet\\w*)\\s*[:\\-–—]?\\s*", "")
                            .replaceAll("(?i)\\s+(?:bunu\\s+[öo][ğg]ren\\w*|[şs]unu\\s+[öo][ğg]ren\\w*|haf[ıi]zana\\s+(?:kaydet\\w*|al\\w*)|akl[ıi]nda\\s+tut\\w*|bunu\\s+kaydet\\w*|[şs]unu\\s+kaydet\\w*|[öo][ğg]ren\\w*|kaydet\\w*|unutma\\w*)\\s*$", "")
                            .trim();
                    if (payload.length() >= 3) {
                        return buildGeneralSaveMemoryAction(payload);
                    }
                }

                // 2f) Implicit common personal facts ("araba plakam 34 ABC 123", "annemin adı Ayşe", "en sevdiğim yemek mantı", "wifi şifrem 12345")
                if (!hasQuestionCue) {
                    Matcher mFact = Pattern.compile("(?i)^(?:benim\\s+)?(araba\\s+plakam|plakam|annemin\\s+ad[ıi]|babam[ıi]n\\s+ad[ıi]|karde[şs]imin\\s+ad[ıi]|ev\\s+adresim|i[şs]\\s+yerim|okulum|b[öo]l[üu]m[üu]m|mesle[ğg]im|telefon\\s+numaram|wifi\\s+[şs]ifrem|kap[ıi]\\s+[şs]ifrem|kap[ıi]\\s+[şs]ifresi|en\\s+sevdi[ğg]im\\s+[a-zçğıöşü]+|favori\\s+[a-zçğıöşü]+)\\s*[:=]?\\s+(.+)$").matcher(msg.trim());
                    if (mFact.find()) {
                        String lbl = capitalizeTr(mFact.group(1).trim());
                        String val = cleanMemoryValue(mFact.group(2));
                        if (!val.isEmpty()) {
                            return new JSONObject()
                                    .put("type", "SAVE_MEMORY")
                                    .put("key", foldTr(lbl).replaceAll("[^a-z0-9]+", "_"))
                                    .put("label", lbl)
                                    .put("value", val)
                                    .put("category", "fact");
                        }
                    }
                }
            }

            // 3) QUERY MEMORY ("hafızanda neler var", "öğrendiklerini söyle", "benim X hesabım ne", "araba plakam neydi")
            if (!hasRemNoun && !mentionsEmailIntent(low)) {
                boolean wantsAllMem = low.contains("hafizanda neler") || low.contains("hafizanda ne var")
                        || low.contains("hafizami goster") || low.contains("hafizayi goster")
                        || low.contains("ogrendiklerini") || low.contains("neler ogrendin")
                        || low.contains("ogrettiklerimi") || low.contains("kaydettiklerimi")
                        || low.contains("kaydettigim seyler") || low.contains("neleri kaydettin")
                        || low.contains("benim hakkimda ne biliyorsun") || low.contains("hakkimda neler biliyorsun");
                if (wantsAllMem) {
                    return new JSONObject().put("type", "QUERY_MEMORY").put("key", "").put("query", "");
                }

                // Asking specifically what their saved account/city/team/name/birthday IS (NOT asking to check/inspect X account updates or trends!)
                if (hasQuestionCue && !hasCheckOrInspectVerb && !low.contains("gelisme") && !low.contains("gundem") && !low.contains("trend")
                        && !low.contains("tweet") && !low.contains("paylas") && !low.contains("mac") && !low.contains("hava")) {
                    if (mentionsXPlatform(low)
                            && (low.contains("hesabim") || low.contains("kullanici adim") || low.contains("benim x") || low.contains("benim twitter"))
                            && !low.contains("hesabimda") && !low.contains("hesabimi") && !low.contains("hesabima")
                            && !low.contains("ne var") && !low.contains("neler var")
                            && !low.contains("neler oluyor") && !low.contains("ne oldu")) {
                        return new JSONObject().put("type", "QUERY_MEMORY").put("key", "x_handle").put("query", "X Hesabım");
                    }
                    if (low.contains("tuttugum takim") || low.contains("benim takimim") || low.contains("takimim ne")) {
                        return new JSONObject().put("type", "QUERY_MEMORY").put("key", "favorite_team").put("query", "Tuttuğum Takım");
                    }
                    if (low.contains("yasadigim sehir") || low.contains("benim sehrim") || low.contains("sehrim ne")) {
                        return new JSONObject().put("type", "QUERY_MEMORY").put("key", "city").put("query", "Şehrim");
                    }
                    if (low.contains("dogum gunum")) {
                        return new JSONObject().put("type", "QUERY_MEMORY").put("key", "birthday").put("query", "Doğum Günüm");
                    }
                    if (low.contains("benim adim") || low.contains("adim ne")) {
                        return new JSONObject().put("type", "QUERY_MEMORY").put("key", "name").put("query", "Adım");
                    }
                    if (low.contains("youtube kanalim")) {
                        return new JSONObject().put("type", "QUERY_MEMORY").put("key", "youtube_channel").put("query", "YouTube Kanalım");
                    }
                    if (low.contains("instagram hesabim") || low.contains("benim instagram")) {
                        return new JSONObject().put("type", "QUERY_MEMORY").put("key", "instagram_handle").put("query", "Instagram Hesabım");
                    }
                    // Dynamic recall: if user asks about ANY custom learned memory ("araba plakam neydi?", "kapı şifresi ne?")
                    if (!mentionsXPlatform(low) && !low.contains("dolar") && !low.contains("euro") && !low.contains("altin") && !low.contains("bitcoin")) {
                        List<JSONObject> memHits = M11TrackerStore.searchMemories(ctx, msg);
                        if (!memHits.isEmpty()) {
                            return new JSONObject().put("type", "QUERY_MEMORY").put("key", "").put("query", msg);
                        }
                    }
                }
            }

            // 4) LIVE X (TWITTER) TRENDS ("bugün X'de gündem ne", "X gündemi", "Twitter'da ne konuşuluyor", "X'te bugün ne var", "dünya X gündemi")
            boolean mentionsAccountOrHandle = low.contains("hesap") || low.contains("hesab") || low.contains("profil")
                    || low.contains("tweet") || low.contains("twit") || low.contains("paylas") || low.contains("@")
                    || !extractExplicitXHandleFromMsg(msg).isEmpty();
            if (mentionsXPlatform(low) && (low.contains("gundem") || low.contains("trend")
                    || low.contains("ne konus") || low.contains("populer") || low.contains("hashtag") || low.contains("etiket")
                    || (!mentionsAccountOrHandle && (low.contains("ne var") || low.contains("neler oluyor") || low.contains("neler var"))))) {
                String reg = low.contains("dunya") || low.contains("global") ? "world" : "turkey";
                return new JSONObject().put("type", "GET_X_TRENDS").put("region", reg);
            }

            // 5) TRACK X ACCOUNT AS AUTONOMOUS MISSION ("@Besiktas X hesabını takip et", "benim X hesabımı takip et")
            if (mentionsXPlatform(low) && !isDeleteOrClearVerb(low)
                    && (low.contains("takip") || low.contains("bildir") || low.contains("haber ver") || low.contains("gorev"))) {
                String explicitHandle = extractExplicitXHandleFromMsg(msg);
                return new JSONObject().put("type", "TRACK_X").put("handle", explicitHandle);
            }

            // 6) CHECK X ACCOUNT UPDATES ("benim X hesabımdaki gelişmeler neler", "x hesabımı kontorol et", "@elonmusk X hesabında ne var", "hesabımı kontrol et", follow-up "kontrol et")
            if (mentionsXPlatform(low) && !isDeleteOrClearVerb(low)) {
                String explicitHandle = extractExplicitXHandleFromMsg(msg);
                boolean useOwn = explicitHandle.isEmpty();
                return new JSONObject()
                        .put("type", "CHECK_X_ACCOUNT")
                        .put("handle", explicitHandle)
                        .put("useOwn", useOwn);
            }
            // 6b) User says "hesabımı kontrol et / hesabıma bak / hesabımdaki gelişmeler" (without repeating "X") while having a saved X handle!
            String savedXHandle = cleanXHandleToken(M11TrackerStore.getMemoryValue(ctx, "x_handle"));
            if (!savedXHandle.isEmpty() && !hasRemNoun && !mentionsEmailIntent(low) && !isDeleteOrClearVerb(low)
                    && !low.contains("banka") && !low.contains("google") && !low.contains("instagram") && !low.contains("youtube")) {
                boolean asksOwnAccount = (low.contains("hesabimi") || low.contains("hesabima") || low.contains("hesabimda") || low.contains("profilimi") || low.contains("profilime"))
                        && (hasCheckOrInspectVerb || low.contains("ne var") || low.contains("neler") || low.contains("ac"));
                boolean shortFollowUpCheck = prevTurnMentionedX(history) && low.length() <= 45
                        && (hasCheckOrInspectVerb || low.contains("ne var") || low.contains("neler"));
                if (asksOwnAccount || shortFollowUpCheck) {
                    return new JSONObject()
                            .put("type", "CHECK_X_ACCOUNT")
                            .put("handle", "")
                            .put("useOwn", true);
                }
            }
            // 6c) Direct "@handle kontrol et / bak / son paylaşımları" without repeating "X"
            if (!hasRemNoun && !mentionsEmailIntent(low) && !isDeleteOrClearVerb(low)
                    && !low.contains("youtube") && !low.contains("instagram") && msg.contains("@") && hasCheckOrInspectVerb) {
                String atH = extractExplicitXHandleFromMsg(msg);
                if (!atH.isEmpty()) {
                    return new JSONObject()
                            .put("type", "CHECK_X_ACCOUNT")
                            .put("handle", atH)
                            .put("useOwn", false);
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static JSONObject buildGeneralSaveMemoryAction(String payload) throws Exception {
        String label = "Kişisel Bilgi";
        String val = cleanMemoryValue(payload);
        int colon = payload.indexOf(':');
        int eq = payload.indexOf('=');
        int splitIdx = (colon > 1 && colon < 42) ? colon : ((eq > 1 && eq < 42) ? eq : -1);
        if (splitIdx > 0) {
            label = capitalizeTr(payload.substring(0, splitIdx).trim());
            val = cleanMemoryValue(payload.substring(splitIdx + 1));
        } else {
            Matcher mKv = Pattern.compile("(?i)^(?:benim\\s+)?([A-Za-zÇĞİÖŞÜçğıöşü]+(?:\\s+[A-Za-zÇĞİÖŞÜçğıöşü]+){0,2}(?:[ıiuü]m|m|ad[ıi]|numaras[ıi]|[şs]ifresi|adresi|kodu))\\s+(.+)$").matcher(payload);
            if (mKv.find()) {
                label = capitalizeTr(mKv.group(1).trim());
                val = cleanMemoryValue(mKv.group(2));
            } else {
                String[] ws = val.split("\\s+");
                if (ws.length >= 4) {
                    label = capitalizeTr(ws[0] + " " + ws[1]);
                }
            }
        }
        String key = foldTr(label).replaceAll("[^a-z0-9]+", "_");
        if (key.isEmpty() || key.equals("kisisel_bilgi")) {
            key = "note_" + Math.abs(foldTr(val).hashCode());
        }
        return new JSONObject()
                .put("type", "SAVE_MEMORY")
                .put("key", key)
                .put("label", label)
                .put("value", val)
                .put("category", "fact");
    }

    private static JSONObject executeSaveMemory(Context ctx, String rawKey, String rawLabel, String rawValue, String rawCat) {
        JSONObject out = new JSONObject();
        try {
            String val = cleanMemoryValue(rawValue);
            if (val.isEmpty()) {
                out.put("ok", false);
                out.put("summary", "🧠 Ne kaydetmemi istersin? Örnek: \"Benim X hesabım @kullaniciadin\", \"Şehrim İzmir\" veya \"Bunu öğren: araba plakam 34 ABC 123\".");
                return out;
            }
            String key = rawKey != null ? rawKey.trim() : "";
            String lbl = rawLabel != null ? rawLabel.trim() : "";
            String cat = rawCat != null ? rawCat.trim() : "fact";
            if ("x_handle".equalsIgnoreCase(key) || foldTr(lbl).contains("x hesab") || foldTr(lbl).contains("twitter")) {
                key = "x_handle";
                lbl = "X Hesabım";
                cat = "account";
                String cleanH = cleanXHandleToken(val);
                if (!cleanH.isEmpty()) val = "@" + cleanH;
            }
            JSONObject saved = M11TrackerStore.upsertMemory(ctx, key, lbl, val, cat);
            if (saved == null) {
                out.put("ok", false);
                out.put("summary", "⚠️ Bilgi hafızaya kaydedilemedi.");
                return out;
            }
            String sLbl = saved.optString("label", "Bilgi");
            String sVal = saved.optString("value", val);
            String extra = "";
            if ("x_handle".equals(saved.optString("key"))) {
                extra = "\n\nArtık \"benim X hesabımdaki gelişmeler neler\" dediğinde " + sVal + " hesabına bakacağım; başka bir @hesap söylersen onu kontrol ederim!";
            } else if ("city".equals(saved.optString("key"))) {
                extra = "\n\nArtık şehir söylemeden \"hava nasıl\" dediğinde " + sVal + " için bakacağım; başka şehir sorarsan onu getiririm!";
            } else if ("favorite_team".equals(saved.optString("key"))) {
                extra = "\n\nArtık \"takımımın maçları\" dediğinde " + sVal + " için bakacağım; başka takım söylersen onu kullanırım!";
            } else {
                extra = "\n\nİstediğin zaman sorabilir veya üstteki 🧠 Hafıza butonundan görüntüleyebilirsin.";
            }
            out.put("ok", true);
            out.put("summary", "🧠 Öğrendim ve hafızama kaydettim!\n• **" + sLbl + ":** " + sVal + extra);
        } catch (Exception e) {
            try { out.put("ok", false); out.put("summary", "⚠️ Hafızaya kaydedilemedi: " + e.getMessage()); } catch (Exception ignored) {}
        }
        return out;
    }

    private static String executeQueryMemory(Context ctx, String key, String query) {
        try {
            if (key != null && !key.trim().isEmpty()) {
                String v = M11TrackerStore.getMemoryValue(ctx, key.trim());
                if (!v.isEmpty()) {
                    String niceLbl = "x_handle".equals(key) ? "X Hesabın"
                            : ("favorite_team".equals(key) ? "Tuttuğun Takım"
                            : ("city".equals(key) ? "Şehrin"
                            : ("birthday".equals(key) ? "Doğum Günün"
                            : ("name".equals(key) ? "Adın"
                            : ("youtube_channel".equals(key) ? "YouTube Kanalın"
                            : ("instagram_handle".equals(key) ? "Instagram Hesabın" : (query.isEmpty() ? key : query)))))));
                    return "🧠 Hafızamda kayıtlı **" + niceLbl + ":** " + v;
                }
                return "🧠 Hafızamda bununla ilgili henüz kayıtlı bir bilgi yok. Bana öğretirsen hemen kaydederim!";
            }
            List<JSONObject> hits = M11TrackerStore.searchMemories(ctx, query);
            if (hits.isEmpty()) {
                if (query == null || query.trim().isEmpty()) {
                    return "🧠 Hafızamda henüz öğrettiğin bir bilgi yok.\n\nÖrnekler:\n• \"Benim X hesabım @kullaniciadin\"\n• \"Şehrim İzmir\"\n• \"Tuttuğum takım Beşiktaş\"\n• \"Bunu öğren: araba plakam 34 ABC 123\"";
                }
                return "🧠 Hafızamda \"" + query + "\" ile ilgili kayıtlı bir bilgi bulamadım. İstersen \"Bunu öğren: ...\" diyerek kaydedebilirsin!";
            }
            StringBuilder sb = new StringBuilder();
            if (query == null || query.trim().isEmpty()) {
                sb.append("🧠 Hafızamda Kayıtlı Bilgilerin (").append(hits.size()).append("):\n\n");
            } else {
                sb.append("🧠 Hafızamdan Bulduğum Bilgi:\n\n");
            }
            for (int i = 0; i < Math.min(25, hits.size()); i++) {
                JSONObject m = hits.get(i);
                sb.append("• **").append(m.optString("label", "Bilgi")).append(":** ")
                        .append(m.optString("value", "")).append("\n");
            }
            return sb.toString().trim();
        } catch (Exception e) {
            return "⚠️ Hafıza okunurken hata oldu: " + e.getMessage();
        }
    }

    private static JSONObject executeDeleteMemory(Context ctx, String scope, String query) {
        JSONObject out = new JSONObject();
        try {
            if ("all".equals(scope) || query == null || query.trim().isEmpty()) {
                int cnt = M11TrackerStore.clearAllMemories(ctx);
                out.put("changed", cnt > 0);
                out.put("summary", cnt > 0
                        ? ("🗑️ Hafızamdaki tüm kişisel bilgiler (" + cnt + " kayıt) temizlendi.")
                        : "🧠 Hafızam zaten boş.");
                return out;
            }
            List<String> removed = M11TrackerStore.deleteMemoryByQuery(ctx, query);
            out.put("changed", !removed.isEmpty());
            out.put("summary", !removed.isEmpty()
                    ? ("🗑️ Hafızamdan sildim:\n• " + String.join("\n• ", removed))
                    : ("🧠 Hafızamda \"" + query + "\" ile eşleşen bir kayıt bulamadım."));
        } catch (Exception e) {
            try { out.put("changed", false); out.put("summary", "⚠️ Hafıza güncellenemedi."); } catch (Exception ignored) {}
        }
        return out;
    }

    // ==================== LIVE X (TWITTER) TRENDS & ACCOUNT UPDATES ====================
    private static List<String> fetchXTrendsList(String region) {
        List<String> trends = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        boolean isWorld = "world".equalsIgnoreCase(region);

        // Source 1: getdaytrends.com (fast, clean, verified live!)
        try {
            String url = isWorld ? "https://getdaytrends.com/" : "https://getdaytrends.com/turkey/";
            String html = httpGet(url, 9000);
            String hrefPat = isWorld
                    ? "<a[^>]*href=\"/trend/[^\"]*\"[^>]*>([^<]+)</a>"
                    : "<a[^>]*href=\"/turkey/trend/[^\"]*\"[^>]*>([^<]+)</a>";
            Matcher m = Pattern.compile(hrefPat, Pattern.CASE_INSENSITIVE).matcher(html);
            while (m.find() && trends.size() < 20) {
                String t = unescapeXml(m.group(1)).trim();
                if (t.length() >= 2 && seen.add(foldTr(t))) trends.add(t);
            }
        } catch (Exception ignored) {}

        // Source 2: trends24.in fallback
        if (trends.size() < 5) {
            try {
                String url = isWorld ? "https://trends24.in/" : "https://trends24.in/turkey/";
                String html = httpGet(url, 9000);
                Matcher mCard = Pattern.compile("<ol[^>]*trend-card__list[^>]*>(.*?)</ol>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE).matcher(html);
                if (mCard.find()) {
                    Matcher ma = Pattern.compile("<a[^>]*>([^<]+)</a>", Pattern.CASE_INSENSITIVE).matcher(mCard.group(1));
                    while (ma.find() && trends.size() < 20) {
                        String t = unescapeXml(ma.group(1)).trim();
                        if (t.length() >= 2 && seen.add(foldTr(t))) trends.add(t);
                    }
                }
            } catch (Exception ignored) {}
        }
        return trends;
    }

    private static JSONObject executeGetXTrends(Context ctx, String originalMsg, String region) {
        JSONObject out = new JSONObject();
        JSONArray links = new JSONArray();
        try {
            boolean isWorld = "world".equalsIgnoreCase(region);
            List<String> trends = fetchXTrendsList(region);
            if (trends.isEmpty()) {
                // Tertiary fallback: Google News X/Twitter agenda
                JSONArray gn = fetchGoogleNewsTr("X gündem OR Twitter gündem", 6);
                if (gn.length() > 0) {
                    StringBuilder sb = new StringBuilder("𝕏 Canlı X (Twitter) Gündem Haberleri:\n\n");
                    for (int i = 0; i < gn.length(); i++) {
                        JSONObject g = gn.getJSONObject(i);
                        sb.append("• ").append(g.optString("title")).append("\n");
                        if (!g.optString("url").isEmpty() && links.length() < 5) {
                            links.put(new JSONObject().put("label", "𝕏 " + g.optString("title")).put("url", g.optString("url")));
                        }
                    }
                    out.put("ok", true);
                    out.put("summary", sb.toString().trim());
                    out.put("links", links);
                    return out;
                }
                out.put("ok", false);
                out.put("summary", "𝕏 Şu an canlı X gündem listesi çekilemedi, biraz sonra tekrar dene.");
                out.put("links", links);
                return out;
            }

            StringBuilder sb = new StringBuilder(isWorld ? "𝕏 Dünya X (Twitter) Canlı Gündemi:\n\n" : "𝕏 Türkiye X (Twitter) Canlı Gündemi:\n\n");
            int lim = Math.min(15, trends.size());
            for (int i = 0; i < lim; i++) {
                String t = trends.get(i);
                sb.append(i + 1).append(". ").append(t).append("\n");
                if (i < 5) {
                    links.put(new JSONObject()
                            .put("label", "𝕏 " + t)
                            .put("url", "https://x.com/search?q=" + URLEncoder.encode(t, "UTF-8")));
                }
            }
            sb.append("\nİstersen herhangi bir başlığı veya @hesabı sor, detayına bakayım!");
            out.put("ok", true);
            out.put("summary", sb.toString().trim());
            out.put("links", links);
        } catch (Exception e) {
            try {
                out.put("ok", false);
                out.put("summary", "⚠️ X gündemi alınamadı: " + e.getMessage());
                out.put("links", links);
            } catch (Exception ignored) {}
        }
        return out;
    }

    private static long parseTwitterDateMs(String raw) {
        if (raw == null || raw.trim().isEmpty()) return 0L;
        try {
            SimpleDateFormat sdf = new SimpleDateFormat("EEE MMM dd HH:mm:ss Z yyyy", Locale.US);
            Date d = sdf.parse(raw.trim());
            return d != null ? d.getTime() : 0L;
        } catch (Exception ignored) {
            return 0L;
        }
    }

    private static String httpGetWithHeaders(String urlStr, int readTimeoutMs, String referer) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        try {
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(8000);
            c.setReadTimeout(readTimeoutMs);
            c.setRequestProperty("User-Agent", DESKTOP_UA);
            c.setRequestProperty("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.8");
            c.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8");
            if (referer != null && !referer.isEmpty()) c.setRequestProperty("Referer", referer);
            int code = c.getResponseCode();
            if (code != 200) throw new RuntimeException("HTTP " + code);
            return readStream(c.getInputStream());
        } finally {
            c.disconnect();
        }
    }

    private static JSONObject fetchXAccountSyndication(String rawHandle, boolean useCache) {
        String handle = cleanXHandleToken(rawHandle);
        if (handle.isEmpty()) return null;
        String cacheKey = handle.toLowerCase(Locale.ROOT);
        if (useCache) {
            synchronized (X_PROFILE_CACHE) {
                Long ts = X_PROFILE_CACHE_TS.get(cacheKey);
                if (ts != null && (System.currentTimeMillis() - ts) < 720_000L && X_PROFILE_CACHE.containsKey(cacheKey)) {
                    return X_PROFILE_CACHE.get(cacheKey);
                }
            }
        }
        String html = null;
        boolean rateLimited = false;
        String[] urls = {
                "https://syndication.twitter.com/srv/timeline-profile/screen-name/" + handle,
                "https://syndication.twitter.com/srv/timeline-profile/screen-name/" + handle + "?showReplies=false"
        };
        for (String u : urls) {
            try {
                html = httpGetWithHeaders(u, 11000, "https://platform.twitter.com/");
                if (html != null && !html.isEmpty()) break;
            } catch (Exception e) {
                String em = e.getMessage() != null ? e.getMessage() : "";
                if (em.contains("429")) {
                    rateLimited = true;
                    break;
                }
            }
        }
        if (html == null || html.isEmpty()) {
            try {
                JSONObject fail = new JSONObject();
                fail.put("handle", handle);
                fail.put("rateLimited", rateLimited);
                fail.put("posts", new JSONArray());
                return fail;
            } catch (Exception ignored) {
                return null;
            }
        }
        try {
            Matcher m = Pattern.compile("id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>", Pattern.DOTALL).matcher(html);
            if (!m.find()) return null;
            JSONObject root = new JSONObject(m.group(1));
            JSONObject pp = root.getJSONObject("props").getJSONObject("pageProps");
            JSONObject timeline = pp.optJSONObject("timeline");
            JSONArray entries = timeline != null ? timeline.optJSONArray("entries") : null;

            List<JSONObject> parsedPosts = new ArrayList<>();
            JSONObject userInfo = null;
            if (entries != null) {
                for (int i = 0; i < entries.length(); i++) {
                    JSONObject ent = entries.optJSONObject(i);
                    JSONObject content = ent != null ? ent.optJSONObject("content") : null;
                    JSONObject tw = content != null ? content.optJSONObject("tweet") : null;
                    if (tw == null) continue;
                    if (userInfo == null) userInfo = tw.optJSONObject("user");
                    String idStr = tw.optString("id_str", "");
                    String text = tw.optString("full_text", tw.optString("text", "")).trim();
                    String createdAt = tw.optString("created_at", "");
                    long ms = parseTwitterDateMs(createdAt);
                    if (text.isEmpty()) continue;
                    JSONObject po = new JSONObject();
                    po.put("id", idStr);
                    po.put("text", text);
                    po.put("createdAt", createdAt);
                    po.put("ts", ms);
                    po.put("likes", tw.optInt("favorite_count", 0));
                    po.put("retweets", tw.optInt("retweet_count", 0));
                    po.put("url", !idStr.isEmpty() ? ("https://x.com/" + handle + "/status/" + idStr) : ("https://x.com/" + handle));
                    parsedPosts.add(po);
                }
            }
            // Sort newest-first by real tweet timestamp (syndication can mix old popular tweets first!)
            parsedPosts.sort((a, b) -> Long.compare(b.optLong("ts", 0L), a.optLong("ts", 0L)));

            JSONArray sortedArr = new JSONArray();
            for (int i = 0; i < Math.min(10, parsedPosts.size()); i++) sortedArr.put(parsedPosts.get(i));

            JSONObject res = new JSONObject();
            res.put("handle", userInfo != null ? userInfo.optString("screen_name", handle) : handle);
            res.put("name", userInfo != null ? userInfo.optString("name", handle) : handle);
            res.put("bio", userInfo != null ? userInfo.optString("description", "") : "");
            res.put("followers", userInfo != null ? userInfo.optInt("followers_count", -1) : -1);
            res.put("rateLimited", false);
            res.put("posts", sortedArr);

            if (sortedArr.length() > 0) {
                synchronized (X_PROFILE_CACHE) {
                    X_PROFILE_CACHE.put(cacheKey, res);
                    X_PROFILE_CACHE_TS.put(cacheKey, System.currentTimeMillis());
                }
            }
            return res;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static boolean verifyXHandleExistsViaOembed(String handle) {
        try {
            String raw = httpGet("https://publish.twitter.com/oembed?url=" + URLEncoder.encode("https://twitter.com/" + handle, "UTF-8"), 6000);
            return raw != null && raw.contains("twitter-timeline");
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String resolveXHandle(String rawInput) {
        if (rawInput == null || rawInput.trim().isEmpty()) return "";
        String low = foldTr(rawInput).trim();
        if (KNOWN_TR_X_HANDLES.containsKey(low)) return KNOWN_TR_X_HANDLES.get(low);
        if (!rawInput.trim().contains(" ")) {
            String direct = cleanXHandleToken(rawInput);
            if (!direct.isEmpty()) return direct;
        }
        // Try DuckDuckGo to resolve display name ("Barış Özcan") -> x.com/BarisOzcan
        try {
            JSONArray ddg = fetchDuckDuckGoWeb("site:x.com " + rawInput.trim(), 4);
            for (int i = 0; i < ddg.length(); i++) {
                String u = ddg.getJSONObject(i).optString("url", "");
                Matcher m = Pattern.compile("(?i)(?:x\\.com|twitter\\.com)/([A-Za-z0-9_]{2,20})").matcher(u);
                if (m.find()) {
                    String cand = cleanXHandleToken(m.group(1));
                    if (!cand.isEmpty() && !cand.equalsIgnoreCase("search") && !cand.equalsIgnoreCase("status") && !cand.equalsIgnoreCase("i")) {
                        return cand;
                    }
                }
            }
        } catch (Exception ignored) {}
        return cleanXHandleToken(rawInput.replaceAll("\\s+", ""));
    }

    private static List<String> collectOwnXInboxAlerts(Context ctx, boolean[] didRefreshEmailOut) {
        List<String> alerts = new ArrayList<>();
        try {
            if (StandaloneImapClient.getAccountCount(ctx) > 0) {
                JSONArray emails = loadEmailsForM11(ctx, true, didRefreshEmailOut);
                for (int i = 0; i < emails.length() && alerts.size() < 6; i++) {
                    JSONObject m = emails.optJSONObject(i);
                    if (m == null) continue;
                    String fromRaw = m.optString("from", "");
                    String fromName = m.optString("fromName", "").trim();
                    String subj = m.optString("subject", "");
                    String fromF = foldTr(fromRaw + " " + fromName);
                    String subjF = foldTr(subj);
                    boolean isXMail = fromF.contains("x.com") || fromF.contains("twitter.com") || fromF.contains("twitter")
                            || fromName.equalsIgnoreCase("X") || fromName.equalsIgnoreCase("X (Twitter)")
                            || subjF.contains("x'te") || subjF.contains("on x") || subjF.contains("x hesab");
                    if (isXMail) {
                        alerts.add("📧 " + (subj.isEmpty() ? "(X Bildirimi)" : subj) + " (" + m.optString("dateText", "") + ")");
                    }
                }
            }
            JSONArray vault = new JSONArray(NotificationVaultStore.getStoredJson(ctx));
            for (int i = 0; i < vault.length() && alerts.size() < 8; i++) {
                JSONObject v = vault.optJSONObject(i);
                if (v == null) continue;
                String app = foldTr(v.optString("appName", "") + " " + v.optString("packageName", ""));
                if (app.contains("twitter") || app.equals("x")) {
                    alerts.add("🔔 " + v.optString("title", "X") + ": " + v.optString("body", ""));
                }
            }
        } catch (Exception ignored) {}
        return alerts;
    }

    private static JSONObject executeCheckXAccount(Context ctx, String originalMsg, String rawHandle, boolean useOwnFlag) {
        JSONObject out = new JSONObject();
        JSONArray links = new JSONArray();
        try {
            String rawSavedOwn = M11TrackerStore.getMemoryValue(ctx, "x_handle");
            String savedOwn = cleanXHandleToken(rawSavedOwn);
            // CRITICAL NON-STICKY RULE: If user specified ANOTHER handle in this message, NEVER replace it with savedOwn!
            String explicitFromMsg = extractExplicitXHandleFromMsg(originalMsg);
            String candidate = !explicitFromMsg.isEmpty() ? explicitFromMsg : (rawHandle != null ? rawHandle.trim() : "");
            boolean isOwnAccount = false;

            if (candidate.isEmpty() || (useOwnFlag && explicitFromMsg.isEmpty())) {
                if (savedOwn.isEmpty()) {
                    out.put("ok", true);
                    out.put("summary", "𝕏 Henüz geçerli bir X (Twitter) kullanıcı adını hafızamda bulamadım.\n\n• \"Benim X hesabım @kullaniciadin\" dersen hemen kaydedip kontrol ederim!\n• İstersen başka bir hesap da sorabilirsin: örn. \"@Besiktas X hesabında ne var?\"");
                    out.put("links", links);
                    return out;
                }
                candidate = savedOwn;
                isOwnAccount = true;
            } else {
                String resolvedCand = resolveXHandle(candidate);
                if (!resolvedCand.isEmpty()) candidate = resolvedCand;
                isOwnAccount = !savedOwn.isEmpty() && savedOwn.equalsIgnoreCase(candidate);
            }

            String handle = cleanXHandleToken(candidate);
            if (handle.isEmpty()) {
                out.put("ok", false);
                out.put("summary", "𝕏 Geçerli bir X kullanıcı adı çıkaramadım. Örnek: \"Benim X hesabım @kullaniciadin\" veya \"@elonmusk X hesabında ne var?\"");
                out.put("links", links);
                return out;
            }

            links.put(new JSONObject().put("label", "𝕏 @" + handle + " Profilini Aç").put("url", "https://x.com/" + handle));

            JSONObject profile = fetchXAccountSyndication(handle, true);
            JSONArray posts = profile != null ? profile.optJSONArray("posts") : null;
            boolean rateLimited = profile != null && profile.optBoolean("rateLimited", false);
            boolean[] didRefreshEmail = new boolean[]{false};
            List<String> ownAlerts = isOwnAccount ? collectOwnXInboxAlerts(ctx, didRefreshEmail) : new ArrayList<>();

            StringBuilder sb = new StringBuilder();
            String dispName = (profile != null && !profile.optString("name", "").isEmpty()) ? profile.optString("name") : ("@" + handle);
            int followers = profile != null ? profile.optInt("followers", -1) : -1;

            sb.append("𝕏 **").append(dispName).append("** (@").append(handle).append(")");
            if (followers >= 0) sb.append(" · ").append(String.format(Locale.ROOT, "%,d", followers)).append(" takipçi");
            sb.append("\n");

            if (posts != null && posts.length() > 0) {
                sb.append("\nSon Paylaşımlar:\n");
                SimpleDateFormat trFmt = new SimpleDateFormat("dd MMM HH:mm", new Locale("tr", "TR"));
                for (int i = 0; i < Math.min(5, posts.length()); i++) {
                    JSONObject p = posts.getJSONObject(i);
                    long ts = p.optLong("ts", 0L);
                    String dt = ts > 0 ? ("[" + trFmt.format(new Date(ts)) + "] ") : "";
                    String txt = p.optString("text", "").replaceAll("\\s+", " ").trim();
                    if (txt.length() > 170) txt = txt.substring(0, 170) + "...";
                    sb.append("• ").append(dt).append(txt).append("\n");
                    if (i < 3 && !p.optString("url", "").isEmpty()) {
                        links.put(new JSONObject().put("label", "🔗 Gönderi #" + (i + 1)).put("url", p.optString("url")));
                    }
                }
            } else {
                // Multi-fallback when syndication is rate-limited (429) or account has few/protected posts
                boolean profileOk = verifyXHandleExistsViaOembed(handle);
                JSONArray ddg = fetchDuckDuckGoWeb("site:x.com/" + handle, 4);
                if (ddg.length() == 0) ddg = fetchDuckDuckGoWeb("\"@" + handle + "\" twitter OR x.com", 4);
                JSONArray news = fetchGoogleNewsTr("\"@" + handle + "\" OR \"" + handle + "\" twitter", 3);

                String geminiGrounded = "";
                String gKey = M11TrackerStore.getGeminiApiKey(ctx);
                if (!gKey.isEmpty() && ddg.length() == 0 && news.length() == 0) {
                    String gSys = "Sen M11 asistanısın. Google Search kullanarak @" + handle + " X (Twitter) hesabının herkese açık son paylaşımları veya güncel gelişmelerini 3-4 kısa Türkçe maddeyle özetle. Sadece gerçek sonuç varsa yaz, yoksa boş bırak. SADECE JSON döndür: {\"reply\":\"...\"}";
                    JSONObject gp = parseLlmJson(callGemini(gKey, M11TrackerStore.MODEL_GEMINI_FLASH, gSys, null, "@" + handle + " x.com son paylaşımları", true));
                    if (gp != null) geminiGrounded = gp.optString("reply", "").trim();
                }

                if (!geminiGrounded.isEmpty()) {
                    sb.append("\nCanlı Arama Özeti:\n").append(geminiGrounded).append("\n");
                } else if (ddg.length() > 0 || news.length() > 0) {
                    sb.append("\nCanlı Web & X Gelişmeleri:\n");
                    for (int i = 0; i < Math.min(3, ddg.length()); i++) {
                        JSONObject w = ddg.getJSONObject(i);
                        sb.append("• ").append(w.optString("title"));
                        String snip = w.optString("snippet", "").trim();
                        if (!snip.isEmpty()) sb.append(" — ").append(snip.length() > 110 ? snip.substring(0, 110) + "..." : snip);
                        sb.append("\n");
                        if (!w.optString("url").isEmpty() && links.length() < 5) {
                            links.put(new JSONObject().put("label", "🌐 " + w.optString("title")).put("url", w.optString("url")));
                        }
                    }
                    for (int i = 0; i < Math.min(2, news.length()); i++) {
                        JSONObject n = news.getJSONObject(i);
                        sb.append("• 📰 ").append(n.optString("title")).append("\n");
                    }
                } else if (ownAlerts.isEmpty()) {
                    if (rateLimited) {
                        sb.append("\n⏳ X sunucuları şu an geçici hız sınırı (rate limit) uyguluyor; birkaç dakika sonra tekrar kontrol edebilirsin veya aşağıdaki linkten profilini doğrudan açabilirsin.");
                    } else if (profileOk) {
                        sb.append("\n✅ @" + handle + " profili X'te aktif görünüyor ancak herkese açık yeni gönderi listelenmedi (hesap gizli/kilitli olabilir veya yeni paylaşım yok).");
                    } else {
                        sb.append("\nℹ️ @" + handle + " için herkese açık yeni paylaşım bulunamadı. Kullanıcı adını kontrol etmek istersen \"Benim X hesabım @doğru_ad\" diyebilirsin.");
                    }
                    if (isOwnAccount) {
                        sb.append("\n💡 İpucu: X uygulamasında e-posta bildirimlerini bağlı Gmail'ine açık tutarsan DM, yeni takipçi ve yanıt bildirimlerini de buradan anında okurum!");
                    }
                }
            }

            if (!ownAlerts.isEmpty()) {
                sb.append("\nHesabına Gelen Son X Bildirimleri (E-Posta & Kasa):\n");
                for (String a : ownAlerts) sb.append("• ").append(a).append("\n");
            }

            out.put("ok", true);
            out.put("emailsChanged", didRefreshEmail[0]);
            out.put("summary", sb.toString().trim());
            out.put("links", links);
        } catch (Exception e) {
            try {
                out.put("ok", false);
                out.put("summary", "⚠️ X hesabı kontrol edilemedi: " + e.getMessage());
                out.put("links", links);
            } catch (Exception ignored) {}
        }
        return out;
    }

    public static JSONObject executeTrackX(Context ctx, String originalMsg, String rawHandle) {
        JSONObject res = new JSONObject();
        JSONArray links = new JSONArray();
        try {
            String explicit = extractExplicitXHandleFromMsg(originalMsg);
            String cand = !explicit.isEmpty() ? explicit : (rawHandle != null ? rawHandle.trim() : "");
            if (cand.isEmpty()) {
                cand = M11TrackerStore.getMemoryValue(ctx, "x_handle");
            }
            if (cand.isEmpty()) {
                res.put("ok", false);
                res.put("summary", "𝕏 Takip edilecek X kullanıcı adını yaz (örn: \"@Besiktas X hesabını takip et\") veya önce \"Benim X hesabım @kullaniciadin\" diyerek kendi hesabını öğret!");
                res.put("links", links);
                return res;
            }
            String handle = resolveXHandle(cand);
            if (handle.isEmpty()) {
                res.put("ok", false);
                res.put("summary", "𝕏 Geçerli bir X kullanıcı adı bulunamadı.");
                res.put("links", links);
                return res;
            }
            JSONObject prof = fetchXAccountSyndication(handle, true);
            JSONArray posts = prof != null ? prof.optJSONArray("posts") : null;
            String latestId = (posts != null && posts.length() > 0) ? posts.getJSONObject(0).optString("id", "") : "";
            String latestTxt = (posts != null && posts.length() > 0) ? posts.getJSONObject(0).optString("text", "") : "Yeni paylaşım bekleniyor";
            if (latestTxt.length() > 110) latestTxt = latestTxt.substring(0, 110) + "...";

            JSONObject tracker = new JSONObject();
            tracker.put("type", "x");
            tracker.put("name", "@" + handle);
            tracker.put("query", handle);
            tracker.put("externalId", handle.toLowerCase(Locale.ROOT));
            tracker.put("enabled", true);
            tracker.put("note", "X'te yeni paylaşım atınca telefon + akıllı saate bildirir");
            tracker.put("lastSeenId", latestId);
            tracker.put("lastTitle", latestTxt);
            tracker.put("lastCheckedMs", System.currentTimeMillis());
            M11TrackerStore.upsertTracker(ctx, tracker);
            M11TrackerStore.appendMissionLog(ctx, "𝕏", "@" + handle + " X görevi eklendi", latestTxt);

            links.put(new JSONObject().put("label", "𝕏 @" + handle).put("url", "https://x.com/" + handle));
            res.put("ok", true);
            res.put("links", links);
            res.put("summary", "𝕏 **@" + handle + "** X takip görevi eklendi!\n🎯 Yeni paylaşım yaptığında telefonuna ve saatine bildirim gelecek.\n"
                    + (!latestId.isEmpty() ? ("\nSon paylaşım: " + latestTxt) : ""));
        } catch (Exception e) {
            try {
                res.put("ok", false);
                res.put("summary", "⚠️ X takip görevi eklenemedi: " + e.getMessage());
                res.put("links", links);
            } catch (Exception ignored) {}
        }
        return res;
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
        if ("email".equals(type)) return "📧";
        if ("x".equals(type)) return "𝕏";
        return "🌐";
    }

    private static JSONArray sanitizePlansArray(JSONArray raw) {
        return sanitizePlansArray(raw, null);
    }

    private static String optCleanStr(JSONObject o, String key) {
        if (o == null || !o.has(key) || o.isNull(key)) return "";
        String v = o.optString(key, "").trim();
        String low = v.toLowerCase(Locale.ROOT);
        if (low.equals("null") || low.equals("undefined") || low.equals("none") || low.equals("n/a") || low.equals("...")) {
            return "";
        }
        return v;
    }

    private static String normalizeIsoDateOrFallback(String rawDate, String fallbackIso) {
        if (rawDate == null) return fallbackIso;
        Matcher m = Pattern.compile("^(20\\d{2})-(0?[1-9]|1[0-2])-(0?[1-9]|[12]\\d|3[01])$").matcher(rawDate.trim());
        if (!m.matches()) return fallbackIso;
        return String.format(Locale.ROOT, "%s-%02d-%02d",
                m.group(1), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
    }

    private static JSONArray sanitizePlansArray(JSONArray raw, String originalUserMsg) {
        JSONArray out = new JSONArray();
        if (raw == null) return out;
        String today = fmtDate(Calendar.getInstance());
        Calendar extractedFromMsg = Calendar.getInstance();
        boolean msgHadExplicitDate = originalUserMsg != null && extractTurkishExplicitDate(originalUserMsg, extractedFromMsg);
        String msgDateIso = fmtDate(extractedFromMsg);
        String msgLow = originalUserMsg != null ? foldTr(originalUserMsg) : "";
        String msgDayPeriod = !msgLow.isEmpty() ? detectTurkishDayPeriod(msgLow) : "";
        List<String> msgExtractedTimes = originalUserMsg != null ? extractTurkishTimes(originalUserMsg, Calendar.getInstance()) : new ArrayList<>();
        boolean msgWantsTimeless = msgLow.contains("saatsiz") || msgLow.contains("alarmsiz")
                || msgLow.contains("saat yok") || msgLow.contains("alarm yok");

        for (int i = 0; i < raw.length(); i++) {
            JSONObject p = raw.optJSONObject(i);
            if (p == null) continue;
            String rawTitle = optCleanStr(p, "title");
            if (rawTitle.isEmpty()) rawTitle = optCleanStr(p, "name");
            if (rawTitle.isEmpty()) rawTitle = optCleanStr(p, "task");
            if (rawTitle.isEmpty()) rawTitle = optCleanStr(p, "label");
            if (rawTitle.isEmpty()) rawTitle = optCleanStr(p, "text");
            if (rawTitle.isEmpty() && originalUserMsg != null) rawTitle = cleanPlanTitle(originalUserMsg);
            if (rawTitle.isEmpty()) rawTitle = "Hatırlatma";
            try {
                // Also extract explicit date if LLM accidentally dumped the date inside the title instead of the date field!
                Calendar titleDateCal = Calendar.getInstance();
                boolean titleHadDate = extractTurkishExplicitDate(rawTitle, titleDateCal);
                String title = cleanPlanTitle(rawTitle);
                if (title.isEmpty()) {
                    // Fallback: if LLM put only a date in title, try cleaning original user message
                    String fromMsg = originalUserMsg != null ? cleanPlanTitle(originalUserMsg) : "";
                    title = !fromMsg.isEmpty() ? fromMsg : "Hatırlatma";
                }

                String d = normalizeIsoDateOrFallback(optCleanStr(p, "date"), today);
                if (d.equals(today)) {
                    if (titleHadDate && !fmtDate(titleDateCal).equals(today)) {
                        d = fmtDate(titleDateCal);
                    } else if (raw.length() == 1 && msgHadExplicitDate && !msgDateIso.equals(today)) {
                        d = msgDateIso;
                    }
                }

                String cat = optCleanStr(p, "cat");
                if (cat.isEmpty()) cat = "personal";
                JSONObject clean = new JSONObject();
                clean.put("title", title);
                clean.put("note", optCleanStr(p, "note"));
                JSONArray ts = p.optJSONArray("times");
                if (ts == null) {
                    String singleT = optCleanStr(p, "time");
                    if (singleT.isEmpty()) singleT = optCleanStr(p, "times");
                    if (!singleT.isEmpty()) {
                        ts = new JSONArray();
                        for (String part : singleT.split("[,;\\s]+")) {
                            if (!part.trim().isEmpty()) ts.put(part.trim());
                        }
                    }
                }
                JSONArray validTs = new JSONArray();
                if (ts != null && !msgWantsTimeless) {
                    for (int k = 0; k < ts.length(); k++) {
                        String hm = ts.optString(k, "").trim().replace('.', ':');
                        if (hm.matches("^([01]?\\d|2[0-3]):[0-5]\\d$")) {
                            String[] sp = hm.split(":");
                            int h = Integer.parseInt(sp[0]);
                            int m = Integer.parseInt(sp[1]);
                            // Auto-correct AM/PM if LLM ignored "akşam" or "sabah" in user's prompt!
                            if (raw.length() == 1 && !msgDayPeriod.isEmpty()) {
                                h = adjustHourForTurkishPeriod(h, msgDayPeriod);
                            }
                            validTs.put(String.format(Locale.ROOT, "%02d:%02d", h, m));
                        }
                    }
                }
                if (validTs.length() == 0 && raw.length() == 1 && !msgExtractedTimes.isEmpty() && !msgWantsTimeless) {
                    for (String mt : msgExtractedTimes) validTs.put(mt);
                }
                // If user omitted the time (and did NOT ask for a timeless note/shopping item), assign a sensible default alarm time so it ALWAYS saves & notifies!
                if (validTs.length() == 0 && raw.length() == 1 && !msgWantsTimeless
                        && !"note".equals(cat) && !"shop".equals(cat) && !msgLow.contains("not al")) {
                    if (d.equals(today)) {
                        Calendar c15 = Calendar.getInstance();
                        c15.add(Calendar.MINUTE, 15);
                        d = fmtDate(c15);
                        validTs.put(fmtHm(c15));
                    } else {
                        validTs.put("09:00");
                    }
                }
                clean.put("date", d);
                clean.put("times", validTs);
                String rep = optCleanStr(p, "repeat");
                clean.put("repeat", rep.isEmpty() ? "once" : rep);
                if (p.optJSONArray("weekdays") != null) clean.put("weekdays", p.optJSONArray("weekdays"));
                clean.put("cat", cat);
                if (p.has("sourceKey") && !p.isNull("sourceKey")) clean.put("sourceKey", p.optString("sourceKey"));
                if (p.has("updateExisting")) clean.put("updateExisting", p.optBoolean("updateExisting", false));
                if (p.has("tone") && !p.isNull("tone")) clean.put("tone", p.optString("tone"));
                int msgAutoDel = originalUserMsg != null ? extractAutoDeleteAfterMinutes(originalUserMsg) : -1;
                int pAutoDelMin = p.has("autoDeleteAfterMin") ? p.optInt("autoDeleteAfterMin", -1)
                        : (p.optBoolean("autoDelete", false) ? 0 : -1);
                int finalAutoDelMin = msgAutoDel == -2 ? -1 : (msgAutoDel >= 0 ? msgAutoDel : pAutoDelMin);
                if (finalAutoDelMin >= 0) {
                    clean.put("autoDelete", true);
                    clean.put("autoDeleteAfterMin", finalAutoDelMin);
                } else if (p.has("autoDelete")) {
                    clean.put("autoDelete", p.optBoolean("autoDelete", false));
                    clean.put("autoDeleteAfterMin", p.optBoolean("autoDelete", false) ? 0 : -1);
                }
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
        return s.replace('İ', 'i').replace('I', 'i')
                .toLowerCase(Locale.ROOT)
                .replace("\u0307", "")
                .replace('ç', 'c').replace('ğ', 'g').replace('ı', 'i')
                .replace('ö', 'o').replace('ş', 's').replace('ü', 'u');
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
