package com.meleven.m11;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.math.BigInteger;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M11 Everyday Life & Power-User Command Engine (v45.0 — 115+ Practical Turkish Commands).
 * Completely isolated from core reminder/email/X/memory guards so ZERO existing commands can break.
 */
public class M11LifeCommands {

    private static final String PREFS = "meleven_m11_life_v45";
    private static final SecureRandom RNG = new SecureRandom();

    private static final String[] TR_MONTHS = {
            "Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran",
            "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık"
    };
    private static final String[] TR_MONTH_KEYS = {
            "ocak", "subat", "mart", "nisan", "mayis", "haziran",
            "temmuz", "agustos", "eylul", "ekim", "kasim", "aralik"
    };
    private static final String[] TR_DAYS = {
            "Pazar", "Pazartesi", "Salı", "Çarşamba", "Perşembe", "Cuma", "Cumartesi"
    };

    private static final String[] TR_PLATES = {
            "", "Adana", "Adıyaman", "Afyonkarahisar", "Ağrı", "Amasya", "Ankara", "Antalya", "Artvin", "Aydın", "Balıkesir",
            "Bilecik", "Bingöl", "Bitlis", "Bolu", "Burdur", "Bursa", "Çanakkale", "Çankırı", "Çorum", "Denizli",
            "Diyarbakır", "Edirne", "Elazığ", "Erzincan", "Erzurum", "Eskişehir", "Gaziantep", "Giresun", "Gümüşhane", "Hakkâri",
            "Hatay", "Isparta", "Mersin", "İstanbul", "İzmir", "Kars", "Kastamonu", "Kayseri", "Kırklareli", "Kırşehir",
            "Kocaeli", "Konya", "Kütahya", "Malatya", "Manisa", "Kahramanmaraş", "Mardin", "Muğla", "Muş", "Nevşehir",
            "Niğde", "Ordu", "Rize", "Sakarya", "Samsun", "Siirt", "Sinop", "Sivas", "Tekirdağ", "Tokat",
            "Trabzon", "Tunceli", "Şanlıurfa", "Uşak", "Van", "Yozgat", "Zonguldak", "Aksaray", "Bayburt", "Karaman",
            "Kırıkkale", "Batman", "Şırnak", "Bartın", "Ardahan", "Iğdır", "Yalova", "Karabük", "Kilis", "Osmaniye", "Düzce"
    };

    private static final Map<String, String[]> WORLD_ZONES = new LinkedHashMap<>();
    static {
        WORLD_ZONES.put("londra", new String[]{"Londra (İngiltere)", "Europe/London"});
        WORLD_ZONES.put("ingiltere", new String[]{"Londra (İngiltere)", "Europe/London"});
        WORLD_ZONES.put("paris", new String[]{"Paris (Fransa)", "Europe/Paris"});
        WORLD_ZONES.put("fransa", new String[]{"Paris (Fransa)", "Europe/Paris"});
        WORLD_ZONES.put("berlin", new String[]{"Berlin (Almanya)", "Europe/Berlin"});
        WORLD_ZONES.put("almanya", new String[]{"Berlin (Almanya)", "Europe/Berlin"});
        WORLD_ZONES.put("amsterdam", new String[]{"Amsterdam (Hollanda)", "Europe/Amsterdam"});
        WORLD_ZONES.put("hollanda", new String[]{"Amsterdam (Hollanda)", "Europe/Amsterdam"});
        WORLD_ZONES.put("roma", new String[]{"Roma (İtalya)", "Europe/Rome"});
        WORLD_ZONES.put("italya", new String[]{"Roma (İtalya)", "Europe/Rome"});
        WORLD_ZONES.put("madrid", new String[]{"Madrid (İspanya)", "Europe/Madrid"});
        WORLD_ZONES.put("ispanya", new String[]{"Madrid (İspanya)", "Europe/Madrid"});
        WORLD_ZONES.put("new york", new String[]{"New York (ABD)", "America/New_York"});
        WORLD_ZONES.put("washington", new String[]{"Washington (ABD)", "America/New_York"});
        WORLD_ZONES.put("abd", new String[]{"New York (ABD)", "America/New_York"});
        WORLD_ZONES.put("amerika", new String[]{"New York (ABD)", "America/New_York"});
        WORLD_ZONES.put("los angeles", new String[]{"Los Angeles (ABD)", "America/Los_Angeles"});
        WORLD_ZONES.put("kaliforniya", new String[]{"Los Angeles (ABD)", "America/Los_Angeles"});
        WORLD_ZONES.put("chicago", new String[]{"Chicago (ABD)", "America/Chicago"});
        WORLD_ZONES.put("toronto", new String[]{"Toronto (Kanada)", "America/Toronto"});
        WORLD_ZONES.put("kanada", new String[]{"Toronto (Kanada)", "America/Toronto"});
        WORLD_ZONES.put("tokyo", new String[]{"Tokyo (Japonya)", "Asia/Tokyo"});
        WORLD_ZONES.put("japonya", new String[]{"Tokyo (Japonya)", "Asia/Tokyo"});
        WORLD_ZONES.put("seul", new String[]{"Seul (Güney Kore)", "Asia/Seoul"});
        WORLD_ZONES.put("kore", new String[]{"Seul (Güney Kore)", "Asia/Seoul"});
        WORLD_ZONES.put("pekin", new String[]{"Pekin (Çin)", "Asia/Shanghai"});
        WORLD_ZONES.put("cin", new String[]{"Pekin (Çin)", "Asia/Shanghai"});
        WORLD_ZONES.put("dubai", new String[]{"Dubai (BAE)", "Asia/Dubai"});
        WORLD_ZONES.put("baku", new String[]{"Bakü (Azerbaycan)", "Asia/Baku"});
        WORLD_ZONES.put("azerbaycan", new String[]{"Bakü (Azerbaycan)", "Asia/Baku"});
        WORLD_ZONES.put("moskova", new String[]{"Moskova (Rusya)", "Europe/Moscow"});
        WORLD_ZONES.put("rusya", new String[]{"Moskova (Rusya)", "Europe/Moscow"});
        WORLD_ZONES.put("sidney", new String[]{"Sidney (Avustralya)", "Australia/Sydney"});
        WORLD_ZONES.put("avustralya", new String[]{"Sidney (Avustralya)", "Australia/Sydney"});
        WORLD_ZONES.put("sao paulo", new String[]{"São Paulo (Brezilya)", "America/Sao_Paulo"});
        WORLD_ZONES.put("brezilya", new String[]{"São Paulo (Brezilya)", "America/Sao_Paulo"});
        WORLD_ZONES.put("mekke", new String[]{"Mekke (Suudi Arabistan)", "Asia/Riyadh"});
        WORLD_ZONES.put("riyad", new String[]{"Riyad (Suudi Arabistan)", "Asia/Riyadh"});
        WORLD_ZONES.put("kahire", new String[]{"Kahire (Mısır)", "Africa/Cairo"});
    }

    private static final String[][] COUNTRY_INFO = {
            {"turkiye", "Türkiye", "Ankara", "+90"},
            {"almanya", "Almanya", "Berlin", "+49"},
            {"ingiltere", "Birleşik Krallık", "Londra", "+44"},
            {"fransa", "Fransa", "Paris", "+33"},
            {"italya", "İtalya", "Roma", "+39"},
            {"ispanya", "İspanya", "Madrid", "+34"},
            {"hollanda", "Hollanda", "Amsterdam", "+31"},
            {"belcika", "Belçika", "Brüksel", "+32"},
            {"isvicre", "İsviçre", "Bern", "+41"},
            {"avusturya", "Avusturya", "Viyana", "+43"},
            {"yunanistan", "Yunanistan", "Atina", "+30"},
            {"bulgaristan", "Bulgaristan", "Sofya", "+359"},
            {"romanya", "Romanya", "Bükreş", "+40"},
            {"polonya", "Polonya", "Varşova", "+48"},
            {"isvec", "İsveç", "Stockholm", "+46"},
            {"norvec", "Norveç", "Oslo", "+47"},
            {"danimarka", "Danimarka", "Kopenhag", "+45"},
            {"finlandiya", "Finlandiya", "Helsinki", "+358"},
            {"portekiz", "Portekiz", "Lizbon", "+351"},
            {"rusya", "Rusya", "Moskova", "+7"},
            {"ukrayna", "Ukrayna", "Kiev", "+380"},
            {"azerbaycan", "Azerbaycan", "Bakü", "+994"},
            {"gurcistan", "Gürcistan", "Tiflis", "+995"},
            {"abd", "ABD", "Washington, D.C.", "+1"},
            {"amerika", "ABD", "Washington, D.C.", "+1"},
            {"kanada", "Kanada", "Ottawa", "+1"},
            {"brezilya", "Brezilya", "Brasília", "+55"},
            {"arjantin", "Arjantin", "Buenos Aires", "+54"},
            {"meksika", "Meksika", "Meksiko", "+52"},
            {"japonya", "Japonya", "Tokyo", "+81"},
            {"kore", "Güney Kore", "Seul", "+82"},
            {"cin", "Çin", "Pekin", "+86"},
            {"hindistan", "Hindistan", "Yeni Delhi", "+91"},
            {"avustralya", "Avustralya", "Kanberra", "+61"},
            {"misir", "Mısır", "Kahire", "+20"},
            {"suudi arabistan", "Suudi Arabistan", "Riyad", "+966"},
            {"bae", "Birleşik Arap Emirlikleri", "Abu Dabi", "+971"},
            {"katar", "Katar", "Doha", "+974"},
            {"kktc", "KKTC", "Lefkoşa", "+90 392"},
            {"kibris", "KKTC / Kıbrıs", "Lefkoşa", "+90 392 / +357"}
    };

    private static final Map<Character, String> MORSE_ENC = new HashMap<>();
    private static final Map<String, Character> MORSE_DEC = new HashMap<>();
    static {
        Object[][] mp = {
                {'A', ".-"}, {'B', "-..."}, {'C', "-.-."}, {'D', "-.."}, {'E', "."}, {'F', "..-."},
                {'G', "--."}, {'H', "...."}, {'I', ".."}, {'J', ".---"}, {'K', "-.-"}, {'L', ".-.."},
                {'M', "--"}, {'N', "-."}, {'O', "---"}, {'P', ".--."}, {'Q', "--.-"}, {'R', ".-."},
                {'S', "..."}, {'T', "-"}, {'U', "..-"}, {'V', "...-"}, {'W', ".--"}, {'X', "-..-"},
                {'Y', "-.--"}, {'Z', "--.."}, {'0', "-----"}, {'1', ".----"}, {'2', "..---"},
                {'3', "...--"}, {'4', "....-"}, {'5', "....."}, {'6', "-...."}, {'7', "--..."},
                {'8', "---.."}, {'9', "----."}
        };
        for (Object[] p : mp) {
            MORSE_ENC.put((Character) p[0], (String) p[1]);
            MORSE_DEC.put((String) p[1], (Character) p[0]);
        }
    }

    // Dedicated life-store delete/clear intents so plan-delete guard never hijacks them!
    public static boolean isLifeDeleteOrClear(String low) {
        if (low == null || low.isEmpty()) return false;
        return low.contains("son harcamayi sil") || low.contains("harcamalari sifirla") || low.contains("butceyi sifirla")
                || low.contains("su sayacini sifirla") || low.contains("suyu sifirla")
                || low.contains("alisveris listesini temizle") || low.contains("market listesini temizle")
                || low.contains("alisveris listesinden") || low.contains("market listesinden")
                || low.contains("not defterini temizle") || low.contains("hizli notlari temizle") || low.contains("son notu sil")
                || low.contains("zincirini sil") || low.contains("zinciri sil") || low.contains("hedefleri temizle");
    }

    // ==================== MAIN ENTRY POINT ====================
    public static JSONObject tryMatchAndExecute(Context ctx, String msg, String low, JSONArray plansList, JSONObject appCtx) {
        if (ctx == null || msg == null || low == null || low.trim().isEmpty()) return null;
        try {
            JSONObject r;
            if ((r = handleHelpAndLifeSummary(ctx, low, plansList, appCtx)) != null) return r;
            if ((r = handleAppPlanPowerTools(ctx, msg, low, plansList)) != null) return r;
            if ((r = handleHealthAndWellness(ctx, msg, low)) != null) return r;
            if ((r = handleFinanceAndBudget(ctx, msg, low)) != null) return r;
            if ((r = handleListsNotesAndParking(ctx, msg, low)) != null) return r;
            if ((r = handleHabitsJournalAndMood(ctx, msg, low)) != null) return r;
            if ((r = handleCalendarPrayerAndWorldTime(ctx, msg, low)) != null) return r;
            if ((r = handleSecurityTextAndConverters(msg, low)) != null) return r;
            if ((r = handleDailyIdeasGamesAndTurkeyGuide(msg, low)) != null) return r;
        } catch (Exception ignored) {}
        return null;
    }

    private static JSONObject makeResult(String reply) {
        return makeResult(reply, null, null);
    }

    private static JSONObject makeResult(String reply, JSONArray plansToAdd, JSONArray links) {
        JSONObject o = new JSONObject();
        try {
            o.put("type", "LIFE_CMD");
            o.put("reply", reply != null ? reply : "");
            if (plansToAdd != null && plansToAdd.length() > 0) o.put("plansToAdd", plansToAdd);
            if (links != null && links.length() > 0) o.put("links", links);
        } catch (Exception ignored) {}
        return o;
    }

    // ==================== CATEGORY 9b: FULL LIFE SUMMARY & CATEGORY HELP ====================
    private static JSONObject handleHelpAndLifeSummary(Context ctx, String low, JSONArray plansList, JSONObject appCtx) {
        if (low.contains("yasam ozetim") || low.contains("her seyin ozeti") || low.contains("tam durum raporu") || low.contains("genel durumum")) {
            String today = fmtDate(Calendar.getInstance());
            int waterMl = getWaterTodayMl(ctx);
            int waterGoal = getPref(ctx).getInt("water_goal_ml", 2500);
            double[] monthFin = computeMonthFinance(ctx);
            JSONArray shop = getArr(ctx, "shopping_list");
            JSONArray habits = getArr(ctx, "habits");
            JSONArray notes = getArr(ctx, "quick_notes");
            int todayActive = 0, todayDone = 0;
            if (plansList != null) {
                for (int i = 0; i < plansList.length(); i++) {
                    JSONObject p = plansList.optJSONObject(i);
                    if (p == null) continue;
                    if (today.equals(p.optString("date")) || "daily".equals(p.optString("repeat"))) {
                        if (p.optBoolean("done", false)) todayDone++; else todayActive++;
                    }
                }
            }
            String park = getPref(ctx).getString("parking_spot", "");
            StringBuilder sb = new StringBuilder("🌟 M11 Tam Günlük Yaşam Özeti (" + today + "):\n\n");
            sb.append("• 📋 Bugünkü Planlar: ").append(todayActive).append(" aktif, ").append(todayDone).append(" tamamlandı\n");
            sb.append("• 💧 Su Takibi: ").append(waterMl).append(" / ").append(waterGoal).append(" ml (%").append(Math.min(100, waterGoal > 0 ? (waterMl * 100 / waterGoal) : 0)).append(")\n");
            sb.append(String.format(Locale.ROOT, "• 💰 Bu Ay Harcama: %.0f TL (Gelir: %.0f TL)\n", monthFin[0], monthFin[1]));
            sb.append("• 🛒 Alışveriş Listesi: ").append(shop.length()).append(" ürün\n");
            sb.append("• 🔥 Alışkanlık Zincirleri: ").append(habits.length()).append(" aktif zincir\n");
            sb.append("• 📝 Hızlı Notlar: ").append(notes.length()).append(" not");
            if (!park.isEmpty()) sb.append("\n• 🅿️ Park Yeri: ").append(park);
            return makeResult(sb.toString());
        }

        if (low.contains("saglik komut") || low.contains("su komut")) {
            return makeResult("💧 Sağlık, Su & Uyku Komutları:\n• \"Su içtim\" / \"2 bardak su içtim\" / \"Su durumum\" / \"Su hedefim 3 litre\"\n• \"75 kg su ihtiyacım\" / \"Boy 180 kilo 78 VKİ\" / \"İdeal kilo 180\"\n• \"Günlük kalori ihtiyacım\" / \"10000 adım kaç kalori\"\n• \"Sabah 7'de kalkacağım kaçta yatmalıyım\" / \"Şimdi uyursam kaçta kalkmalıyım\"\n• \"Nefes egzersizi\" / \"Göz molası\" / \"Kilom 76 kaydet\" / \"Kilo geçmişim\" / \"İlacımı içtim\"");
        }
        if (low.contains("finans komut") || low.contains("butce komut") || low.contains("harcama komut")) {
            return makeResult("💰 Bütçe, Harcama & Finans Komutları:\n• \"Harcama ekle 250 TL market\" / \"Gelir ekle 15000 TL maaş\" / \"Harcamalarım\"\n• \"Aylık bütçem 20000 TL\" / \"Son harcamayı sil\"\n• \"Ahmet'e 500 TL borcum var\" / \"Mehmet'ten 300 TL alacağım var\" / \"Borçlarım\"\n• \"1000 TL %20 KDV dahil kaç\" / \"2500 TL %35 indirimli kaç\"\n• \"1800 TL 4 kişi kişi başı kaç\" / \"850 TL %10 bahşiş\"\n• \"100000 TL 12 ay %3.5 faiz taksit kaç\" / \"50000 TL %45 faiz 30 gün getirisi\"\n• \"500 km 6.5 litre yakıt maliyeti\" / \"2000 watt 5 saat kaç TL yakar\" / \"Aylık 45000 TL saatlik kaç\"");
        }
        if (low.contains("liste komut") || low.contains("not komut")) {
            return makeResult("🛒 Liste, Not & Zincir Komutları:\n• \"Alışveriş listesine süt yumurta ekle\" / \"Alışveriş listem\" / \"Süt aldım\"\n• \"Not defterine yaz: ...\" / \"Not defterim\" / \"Notlarımda ... ara\"\n• \"Arabayı B2 mavi sütuna park ettim\" / \"Arabayı nereye park ettim\"\n• \"İzleme listesine Interstellar ekle\" / \"İzleme listem\" / \"Okuma listesine 1984 ekle\"\n• \"Tatil valiz listesi\" / \"Kamp listesi\" / \"Hediye fikri ekle: ...\" / \"Link kaydet ...\"\n• \"Zincir ekle spor\" / \"Zincirlerim\" / \"Günlük yaz: ...\" / \"Modum mutlu\" / \"Hedef ekle: ...\"");
        }
        if (low.contains("arac komut") || low.contains("donusturucu komut") || low.contains("takvim komut")) {
            return makeResult("🛠️ Araçlar, Takvim & Türkiye Rehberi:\n• \"Şifre üret\" / \"16 haneli şifre\" / \"PIN kodu üret\"\n• \"Namaz vakitleri\" / \"Akşam ezanı kaçta\" / \"Resmi tatiller\"\n• \"Londra'da saat kaç\" / \"Tokyo saati\" / \"Türkiye ile Almanya saat farkı\"\n• \"15 Haziran'a kaç gün var\" / \"45 gün sonra hangi gün\" / \"15 Mayıs 2002 kaç yaşındayım\"\n• \"34 nerenin plakası\" / \"İzmir plaka kodu\" / \"Almanya telefon kodu\" / \"Japonya başkenti\"\n• \"Kelime say: ...\" / \"Mors kodu: merhaba\" / \"Roma rakamı 2027\" / \"255 binary kaç\"\n• \"TC doğrula ...\" / \"IBAN doğrula TR...\" / \"50 GB 100 mbps ne kadar sürede iner\"\n• \"Akşam ne yesem\" / \"Film öner\" / \"Kitap öner\" / \"Motivasyon sözü\" / \"Taş kağıt makas\" / \"Acil numaralar\"");
        }
        if (low.contains("tum komutlari goster") || low.contains("butun komutlar") || low.contains("yeni komutlar")) {
            return makeResult("🚀 M11 AI — 115+ Günlük Hayat Komut Kategorileri:\n\n"
                    + "1. 📋 Plan Şablonları: \"Sabah rutini kur\", \"Akşam rutini kur\", \"Ders programı kur\", \"Spor rutini kur\", \"Sıradaki planım ne?\", \"Boş saatlerim\", \"Günü kapat\"\n"
                    + "2. 💧 Sağlık & Su: \"Su içtim\", \"Su durumum\", \"VKİ hesapla\", \"Kaçta yatmalıyım?\", \"Nefes egzersizi\", \"Kilom 76 kaydet\", \"İlacımı içtim\"\n"
                    + "3. 💰 Bütçe & Finans: \"Harcama ekle 250 TL market\", \"Harcamalarım\", \"Ahmet'e 500 TL borcum var\", \"KDV / İndirim / Taksit / Bahşiş / Yakıt hesapla\"\n"
                    + "4. 🛒 Listeler & Park: \"Alışveriş listesine ... ekle\", \"Not defterine yaz: ...\", \"Arabayı ... park ettim\", \"İzleme / Okuma listem\", \"Valiz listesi\"\n"
                    + "5. 🔥 Alışkanlık & Günlük: \"Zincir ekle spor\", \"Zincirlerim\", \"Günlük yaz: ...\", \"Modum harika\", \"Hedef ekle: ...\"\n"
                    + "6. 📅 Takvim & Namaz: \"Namaz vakitleri\", \"Londra'da saat kaç\", \"Resmi tatiller\", \"15 Haziran'a kaç gün var\", \"Yaş / Burç hesapla\"\n"
                    + "7. 🔐 Araçlar: \"Şifre üret\", \"Mors kodu\", \"Roma rakamı\", \"Binary/Hex\", \"TC/IBAN doğrula\", \"İndirme süresi\", \"Plaka / Ülke kodu\"\n"
                    + "8. 🍽️ Günlük Fikir & Hızlı Alarmlar: \"Akşam ne yesem\", \"Film/Kitap öner\", \"Motivasyon\", \"Çay/Makarna/Fırın/Şekerleme alarmı\", \"Acil numaralar\"\n\n"
                    + "Detay için \"sağlık komutları\", \"finans komutları\", \"liste komutları\", \"araç komutları\" veya \"yaşam özetim\" diyebilirsin!");
        }
        return null;
    }

    // ==================== CATEGORY 1: IN-APP PLAN POWER TOOLS & ROUTINE TEMPLATES (16) ====================
    private static JSONObject handleAppPlanPowerTools(Context ctx, String msg, String low, JSONArray plansList) throws Exception {
        Calendar now = Calendar.getInstance();
        String today = fmtDate(now);

        // 1-6) One-tap Routine Plan Templates (Morning, Evening, Study, Workout, Water Reminders, Med Routine)
        boolean wantsBuild = low.contains("kur") || low.contains("ekle") || low.contains("olustur") || low.contains("baslat") || low.contains("yap");
        if (wantsBuild && low.contains("sabah rutini")) {
            JSONArray ps = new JSONArray();
            ps.put(makePlan("🌅 Uyanış & 1 Bardak Su", "M11 Sabah Rutini", today, "07:30", "daily", "habit"));
            ps.put(makePlan("🍳 Sağlıklı Kahvaltı", "M11 Sabah Rutini", today, "08:00", "daily", "habit"));
            ps.put(makePlan("📋 Günün Planını Gözden Geçir", "M11 Sabah Rutini", today, "08:30", "daily", "work"));
            return makeResult("🌅 Günlük **Sabah Rutini** (07:30 · 08:00 · 08:30) planlarına eklendi ve alarmları kuruldu!", ps, null);
        }
        if (wantsBuild && low.contains("aksam rutini")) {
            JSONArray ps = new JSONArray();
            ps.put(makePlan("📵 Ekranları Kapat & Dinlen", "M11 Akşam Rutini", today, "21:30", "daily", "habit"));
            ps.put(makePlan("📖 20 Dk Kitap Oku", "M11 Akşam Rutini", today, "22:15", "daily", "habit"));
            ps.put(makePlan("🌙 Uyku Vakti", "M11 Akşam Rutini", today, "23:00", "daily", "habit"));
            return makeResult("🌙 Günlük **Akşam Rutini** (21:30 · 22:15 · 23:00) planlarına eklendi!", ps, null);
        }
        if (wantsBuild && (low.contains("ders programi") || low.contains("calisma programi") || low.contains("calisma plani"))) {
            JSONArray ps = new JSONArray();
            Calendar c1 = (Calendar) now.clone(); c1.add(Calendar.MINUTE, 10);
            Calendar c2 = (Calendar) c1.clone(); c2.add(Calendar.MINUTE, 55);
            Calendar c3 = (Calendar) c2.clone(); c3.add(Calendar.MINUTE, 55);
            ps.put(makePlan("📚 Ders Bloğu #1 (45 dk)", "Odaklan + 10 dk mola", fmtDate(c1), fmtHm(c1), "once", "work"));
            ps.put(makePlan("📚 Ders Bloğu #2 (45 dk)", "Odaklan + 10 dk mola", fmtDate(c2), fmtHm(c2), "once", "work"));
            ps.put(makePlan("📝 Ders Bloğu #3 & Tekrar", "Öğrendiklerini özetle", fmtDate(c3), fmtHm(c3), "once", "work"));
            return makeResult("📚 3 Blokluk **Ders Çalışma Programı** (" + fmtHm(c1) + " · " + fmtHm(c2) + " · " + fmtHm(c3) + ") planlarına eklendi!", ps, null);
        }
        if (wantsBuild && (low.contains("spor programi") || low.contains("spor rutini") || low.contains("antrenman rutini") || low.contains("antrenman programi"))) {
            JSONArray ps = new JSONArray();
            ps.put(makePlan("🏃 Isınma & Esneme (10 dk)", "M11 Spor Rutini", today, "18:00", "weekdays", "habit"));
            ps.put(makePlan("💪 Ana Antrenman (40 dk)", "M11 Spor Rutini", today, "18:15", "weekdays", "habit"));
            ps.put(makePlan("🧘 Soğuma & Su Takviyesi", "M11 Spor Rutini", today, "19:00", "weekdays", "habit"));
            return makeResult("💪 Hafta içi **Spor & Antrenman Rutini** (18:00 · 18:15 · 19:00) kuruldu!", ps, null);
        }
        if (wantsBuild && (low.contains("su icme hatirlatici") || low.contains("su hatirlatici") || low.contains("su rutini"))) {
            JSONArray ps = new JSONArray();
            JSONObject p = makePlan("💧 Su İçmeyi Unutma", "Günde 5 kez düzenli su hatırlatması", today, "10:00", "daily", "habit");
            p.put("times", new JSONArray().put("10:00").put("13:00").put("16:00").put("19:00").put("21:00"));
            ps.put(p);
            return makeResult("💧 Günlük **Su İçme Hatırlatıcısı** (10:00, 13:00, 16:00, 19:00, 21:00) eklendi!", ps, null);
        }
        if (wantsBuild && (low.contains("ilac rutini") || low.contains("vitamin rutini") || low.contains("vitamin hatirlatici"))) {
            JSONArray ps = new JSONArray();
            JSONObject p = makePlan("💊 İlaç / Vitamin Vakti", "Sabah ve akşam düzenli hatırlatma", today, "09:00", "daily", "urgent");
            p.put("times", new JSONArray().put("09:00").put("21:00"));
            ps.put(p);
            return makeResult("💊 Günlük **İlaç / Vitamin Rutini** (09:00 ve 21:00) eklendi!", ps, null);
        }

        // 7) Next upcoming plan ("sıradaki planım ne", "en yakın hatırlatmam ne", "şimdi ne yapmalıyım")
        if (low.contains("siradaki plan") || low.contains("siradaki hatirlat") || low.contains("en yakin plan")
                || low.contains("en yakin hatirlat") || low.contains("simdi ne yapmaliyim") || low.contains("sirada ne var")) {
            if (plansList == null || plansList.length() == 0) {
                return makeResult("📋 Şu an yaklaşan bir planın görünmüyor — tamamen serbestsin!");
            }
            String nowKey = today + " " + fmtHm(now);
            String bestKey = null;
            JSONObject bestP = null;
            String bestTm = "";
            for (int i = 0; i < plansList.length(); i++) {
                JSONObject p = plansList.optJSONObject(i);
                if (p == null || p.optBoolean("done", false)) continue;
                String pd = "daily".equals(p.optString("repeat")) ? today : p.optString("date", "");
                if (pd.compareTo(today) < 0) continue;
                JSONArray ts = p.optJSONArray("times");
                if (ts != null && ts.length() > 0) {
                    for (int k = 0; k < ts.length(); k++) {
                        String hm = ts.optString(k, "");
                        String candKey = pd + " " + hm;
                        if (candKey.compareTo(nowKey) >= 0 && (bestKey == null || candKey.compareTo(bestKey) < 0)) {
                            bestKey = candKey; bestP = p; bestTm = hm;
                        }
                    }
                } else {
                    String candKey = pd + " 23:59";
                    if (bestKey == null || candKey.compareTo(bestKey) < 0) {
                        bestKey = candKey; bestP = p; bestTm = "Saatsiz";
                    }
                }
            }
            if (bestP == null) return makeResult("🎉 Önünde bekleyen aktif bir plan kalmadı — günün rahat!");
            return makeResult("⏭️ Sıradaki En Yakın Planın:\n• **" + bestP.optString("title") + "**\n• Tarih/Saat: " + bestP.optString("date") + " · " + bestTm
                    + (!bestP.optString("note", "").isEmpty() ? ("\n• Not: " + bestP.optString("note")) : ""));
        }

        // 8) Free time slots today ("bugün boş saatlerim", "ne zaman müsaitim", "boş vaktim var mı")
        if (low.contains("bos saatlerim") || low.contains("ne zaman musaitim") || low.contains("bos vaktim") || low.contains("bos zamanim")) {
            boolean[] busy = new boolean[24];
            if (plansList != null) {
                for (int i = 0; i < plansList.length(); i++) {
                    JSONObject p = plansList.optJSONObject(i);
                    if (p == null || p.optBoolean("done", false)) continue;
                    if (!today.equals(p.optString("date")) && !"daily".equals(p.optString("repeat"))) continue;
                    JSONArray ts = p.optJSONArray("times");
                    if (ts != null) {
                        for (int k = 0; k < ts.length(); k++) {
                            String hm = ts.optString(k, "");
                            if (hm.length() >= 2) {
                                try { busy[Integer.parseInt(hm.substring(0, 2))] = true; } catch (Exception ignored) {}
                            }
                        }
                    }
                }
            }
            int curH = Math.max(8, now.get(Calendar.HOUR_OF_DAY));
            List<String> freeRanges = new ArrayList<>();
            int st = -1;
            for (int h = curH; h <= 22; h++) {
                if (!busy[h]) {
                    if (st == -1) st = h;
                } else {
                    if (st != -1) { freeRanges.add(String.format(Locale.ROOT, "%02d:00–%02d:00", st, h)); st = -1; }
                }
            }
            if (st != -1) freeRanges.add(String.format(Locale.ROOT, "%02d:00–23:00", st));
            return makeResult(freeRanges.isEmpty()
                    ? "📅 Bugün neredeyse her saat dolu görünüyor!"
                    : "🕒 Bugün Müsait Olduğun Saat Aralıkları:\n• " + String.join("\n• ", freeRanges));
        }

        // 9-15) Smart Plan Filters (timeless, recurring, urgent, tomorrow load, weekend, completed today, this month)
        if (low.contains("saatsiz plan") || low.contains("alarmsiz plan") || low.contains("saatsiz hatirlat") || low.contains("alarmsiz hatirlat")) {
            return makeResult(filterPlansText(plansList, "timeless", "🔕 Saatsiz / Alarmsız Planların"));
        }
        if (low.contains("rutinlerim") || low.contains("tekrarlayan plan") || low.contains("tekrarlayan hatirlat")) {
            return makeResult(filterPlansText(plansList, "recurring", "🔁 Tekrarlayan Rutinlerin"));
        }
        if (low.contains("acil plan") || low.contains("oncelikli isler") || low.contains("acil hatirlatmalarim")) {
            return makeResult(filterPlansText(plansList, "urgent", "🚨 Acil / Öncelikli Planların"));
        }
        if (low.contains("yarin yogun muyum") || low.contains("yarin kac plan") || low.contains("yarinki yogunluk")) {
            Calendar tom = (Calendar) now.clone(); tom.add(Calendar.DAY_OF_YEAR, 1);
            String tomIso = fmtDate(tom);
            int cnt = 0;
            StringBuilder sb = new StringBuilder();
            if (plansList != null) {
                for (int i = 0; i < plansList.length(); i++) {
                    JSONObject p = plansList.optJSONObject(i);
                    if (p != null && (tomIso.equals(p.optString("date")) || "daily".equals(p.optString("repeat")))) {
                        cnt++;
                        if (cnt <= 8) sb.append("• ").append(p.optString("title")).append("\n");
                    }
                }
            }
            String load = cnt == 0 ? "Tamamen boş 😎" : (cnt <= 3 ? "Hafif ve rahat 👍" : (cnt <= 6 ? "Orta yoğunlukta ⚡" : "Oldukça yoğun 🔥"));
            return makeResult("📆 Yarınki Yoğunluğun (" + tomIso + "): **" + cnt + " plan** — " + load + (cnt > 0 ? ("\n\n" + sb.toString().trim()) : ""));
        }
        if (low.contains("hafta sonu plan") || low.contains("hafta sonu ne var") || low.contains("haftasonu plan")) {
            Calendar sat = (Calendar) now.clone();
            int diff = (Calendar.SATURDAY - sat.get(Calendar.DAY_OF_WEEK) + 7) % 7;
            sat.add(Calendar.DAY_OF_YEAR, diff);
            Calendar sun = (Calendar) sat.clone(); sun.add(Calendar.DAY_OF_YEAR, 1);
            String satIso = fmtDate(sat), sunIso = fmtDate(sun);
            StringBuilder sb = new StringBuilder("🎉 Hafta Sonu Planların (" + satIso + " & " + sunIso + "):\n\n");
            int cnt = 0;
            if (plansList != null) {
                for (int i = 0; i < plansList.length(); i++) {
                    JSONObject p = plansList.optJSONObject(i);
                    if (p == null) continue;
                    String pd = p.optString("date", "");
                    if (satIso.equals(pd) || sunIso.equals(pd)) {
                        cnt++;
                        sb.append("• ").append(pd).append(" — ").append(p.optString("title")).append("\n");
                    }
                }
            }
            return makeResult(cnt == 0 ? "🎉 Hafta sonu için kayıtlı planın yok — keyfine bak!" : sb.toString().trim());
        }
        if (low.contains("bugun neleri bitirdim") || low.contains("tamamlanan planlarim") || low.contains("bitirdigim plan")) {
            return makeResult(filterPlansText(plansList, "done", "✅ Tamamlanan Planların"));
        }
        if (low.contains("bu ayki plan") || low.contains("bu ay neler var")) {
            String ym = today.substring(0, 7);
            StringBuilder sb = new StringBuilder("🗓️ Bu Ayki Planların (" + ym + "):\n\n");
            int cnt = 0;
            if (plansList != null) {
                for (int i = 0; i < plansList.length(); i++) {
                    JSONObject p = plansList.optJSONObject(i);
                    if (p != null && p.optString("date", "").startsWith(ym)) {
                        cnt++;
                        if (cnt <= 15) sb.append(p.optBoolean("done") ? "✅ " : "• ").append(p.optString("date")).append(" — ").append(p.optString("title")).append("\n");
                    }
                }
            }
            return makeResult(cnt == 0 ? "🗓️ Bu ay kayıtlı planın yok." : (sb.toString().trim() + (cnt > 15 ? ("\n... ve +" + (cnt - 15) + " plan daha") : "")));
        }
        // 16) Close the day / Evening review
        if (low.contains("gunu kapat") || low.contains("gun sonu ozeti") || low.contains("aksam degerlendirmesi")) {
            int done = 0, left = 0;
            if (plansList != null) {
                for (int i = 0; i < plansList.length(); i++) {
                    JSONObject p = plansList.optJSONObject(i);
                    if (p != null && (today.equals(p.optString("date")) || "daily".equals(p.optString("repeat")))) {
                        if (p.optBoolean("done")) done++; else left++;
                    }
                }
            }
            int water = getWaterTodayMl(ctx);
            double[] fin = computeTodayExpense(ctx);
            return makeResult("🌙 Gün Sonu Değerlendirmesi (" + today + "):\n\n"
                    + "• ✅ Tamamlanan Plan: " + done + " · Kalan: " + left + (left > 0 ? " (\"gecikenleri yarına taşı\" diyebilirsin)" : " 🎉") + "\n"
                    + "• 💧 İçilen Su: " + water + " ml\n"
                    + String.format(Locale.ROOT, "• 💸 Bugünkü Harcama: %.0f TL\n", fin[0])
                    + "• ✨ İstersen \"günlük yaz: ...\" veya \"modum ...\" diyerek bugünü kaydedebilirsin. İyi dinlenmeler!");
        }
        return null;
    }

    private static String filterPlansText(JSONArray plansList, String mode, String header) {
        if (plansList == null || plansList.length() == 0) return header + ": Kayıtlı plan yok.";
        StringBuilder sb = new StringBuilder(header).append(":\n\n");
        int cnt = 0;
        for (int i = 0; i < plansList.length(); i++) {
            JSONObject p = plansList.optJSONObject(i);
            if (p == null) continue;
            JSONArray ts = p.optJSONArray("times");
            boolean hasTime = ts != null && ts.length() > 0;
            boolean ok = false;
            if ("timeless".equals(mode)) ok = !hasTime && !p.optBoolean("done");
            else if ("recurring".equals(mode)) ok = !"once".equals(p.optString("repeat", "once"));
            else if ("urgent".equals(mode)) ok = "urgent".equals(p.optString("cat")) && !p.optBoolean("done");
            else if ("done".equals(mode)) ok = p.optBoolean("done");
            if (ok) {
                cnt++;
                if (cnt <= 15) {
                    sb.append(p.optBoolean("done") ? "✅ " : "• ").append(p.optString("title"))
                            .append(" (").append(p.optString("date"))
                            .append(hasTime ? (" " + ts.optString(0)) : "").append(")\n");
                }
            }
        }
        return cnt == 0 ? (header + ": Eşleşen kayıt yok.") : sb.toString().trim();
    }

    // ==================== CATEGORY 2: HEALTH, WATER, SLEEP, BODY & BREATHING (14) ====================
    private static JSONObject handleHealthAndWellness(Context ctx, String msg, String low) throws Exception {
        // 17-20) Persistent Water Tracker
        if (low.contains("su sayacini sifirla") || low.contains("suyu sifirla")) {
            setWaterTodayMl(ctx, 0);
            return makeResult("💧 Bugünkü su sayacı sıfırlandı (0 ml).");
        }
        if ((low.contains("su hedefim") || low.contains("su hedefi")) && Pattern.compile("\\d").matcher(low).find()) {
            double num = extractFirstDouble(low);
            int ml = (low.contains("ml") || num > 20) ? (int) Math.round(num) : (int) Math.round(num * 1000);
            ml = Math.max(500, Math.min(8000, ml));
            getPref(ctx).edit().putInt("water_goal_ml", ml).apply();
            return makeResult("💧 Günlük su hedefin **" + ml + " ml** (" + String.format(Locale.ROOT, "%.1f L", ml / 1000.0) + ") olarak kaydedildi!");
        }
        if ((low.contains("su ictim") || low.contains("bardak su") || low.contains("litre su ictim") || low.contains("ml su ictim"))
                && !low.contains("kac") && !low.contains("ne kadar")) {
            int addMl = 250;
            Matcher mMl = Pattern.compile("(\\d{2,4})\\s*ml").matcher(low);
            Matcher mL = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*(?:l|lt|litre)").matcher(low);
            Matcher mB = Pattern.compile("(\\d{1,2})\\s*bardak").matcher(low);
            if (mMl.find()) addMl = Integer.parseInt(mMl.group(1));
            else if (mL.find()) addMl = (int) Math.round(Double.parseDouble(mL.group(1).replace(',', '.')) * 1000);
            else if (mB.find()) addMl = Integer.parseInt(mB.group(1)) * 250;
            int total = getWaterTodayMl(ctx) + addMl;
            setWaterTodayMl(ctx, total);
            int goal = getPref(ctx).getInt("water_goal_ml", 2500);
            int pct = Math.min(100, goal > 0 ? (total * 100 / goal) : 0);
            return makeResult("💧 +" + addMl + " ml su eklendi! Bugün toplam: **" + total + " / " + goal + " ml** (%" + pct + ")"
                    + (total >= goal ? " 🎉 Günlük hedefini tamamladın!" : (" · Kalan: " + (goal - total) + " ml")));
        }
        if (low.contains("su durumum") || low.contains("ne kadar su ictim") || low.contains("kac litre su ictim") || low.contains("kac bardak su") || low.equals("su takibi")) {
            int total = getWaterTodayMl(ctx);
            int goal = getPref(ctx).getInt("water_goal_ml", 2500);
            int pct = Math.min(100, goal > 0 ? (total * 100 / goal) : 0);
            return makeResult("💧 Bugünkü Su Takibin:\n• İçilen: **" + total + " ml** (" + (total / 250) + " bardak)\n• Hedef: " + goal + " ml (%" + pct + ")\n• Kalan: " + Math.max(0, goal - total) + " ml");
        }

        // 21) Water need by weight
        if (low.contains("su ihtiyacim") || low.contains("kac litre su icmeliyim")) {
            double kg = extractFirstDouble(low);
            if (kg < 25 || kg > 250) kg = getPref(ctx).getFloat("last_weight_kg", 75f);
            double liters = kg * 0.035;
            return makeResult(String.format(Locale.ROOT, "💧 **%.0f kg** için önerilen günlük su ihtiyacı: **%.2f litre** (~%d bardak).", kg, liters, (int) Math.round(liters * 4)));
        }

        // 22) BMI / VKİ calculator
        if (low.contains("vki") || low.contains("bmi") || low.contains("vucut kitle")) {
            List<Double> nums = extractAllDoubles(low);
            if (nums.size() >= 2) {
                double a = nums.get(0), b = nums.get(1);
                double cm = a > 120 ? a : (b > 120 ? b : (a < 2.5 ? a * 100 : 175));
                double kg = (cm == a || cm == a * 100) ? b : a;
                double m = cm / 100.0;
                double bmi = kg / (m * m);
                String cat = bmi < 18.5 ? "Zayıf" : (bmi < 25 ? "Normal ✅" : (bmi < 30 ? "Fazla Kilolu" : "Obez"));
                return makeResult(String.format(Locale.ROOT, "⚖️ VKİ (BMI) Sonucu (%.0f cm · %.1f kg):\n• VKİ: **%.1f** — %s", cm, kg, bmi, cat));
            }
            return makeResult("⚖️ VKİ hesaplamak için boy ve kilonu yaz (örn: \"Boy 180 kilo 78 VKİ\").");
        }

        // 23) Daily Calories / BMR
        if (low.contains("gunluk kalori") || low.contains("bmr hesapla") || low.contains("kalori ihtiyacim")) {
            List<Double> nums = extractAllDoubles(low);
            double kg = nums.size() >= 1 ? nums.get(0) : getPref(ctx).getFloat("last_weight_kg", 75f);
            double cm = nums.size() >= 2 ? nums.get(1) : 175;
            if (kg > 120 && cm <= 120) { double tmp = kg; kg = cm; cm = tmp; }
            double age = nums.size() >= 3 ? nums.get(2) : 25;
            double bmr = 10 * kg + 6.25 * cm - 5 * age + 5;
            return makeResult(String.format(Locale.ROOT, "🔥 Günlük Kalori Tahmini (%.0f kg, %.0f cm, %.0f yaş):\n• Bazal (BMR): **%.0f kcal**\n• Hafif Hareketli: **%.0f kcal**\n• Aktif / Sporlu: **%.0f kcal**\n• Kilo Vermek İçin: ~**%.0f kcal**", kg, cm, age, bmr, bmr * 1.375, bmr * 1.55, bmr * 1.375 - 400));
        }

        // 24) Ideal weight
        if (low.contains("ideal kilo")) {
            double cm = extractFirstDouble(low);
            if (cm < 120 || cm > 230) return makeResult("⚖️ İdeal kilo için boyunu yaz (örn: \"180 cm ideal kilo kaç\").");
            double minKg = 19.5 * (cm / 100.0) * (cm / 100.0);
            double maxKg = 24.5 * (cm / 100.0) * (cm / 100.0);
            return makeResult(String.format(Locale.ROOT, "⚖️ **%.0f cm** boy için sağlıklı ideal kilo aralığı: **%.1f kg – %.1f kg**.", cm, minKg, maxKg));
        }

        // 25) Sleep cycle calculator (90-min cycles + 15 min fall asleep)
        if (low.contains("kacta yatmaliyim") || low.contains("kacta uyumaliyim") || low.contains("simdi uyursam") || low.contains("uyku dongusu")) {
            if (low.contains("simdi uyursam") || low.contains("su an uyursam")) {
                Calendar c = Calendar.getInstance();
                c.add(Calendar.MINUTE, 15);
                StringBuilder sb = new StringBuilder("😴 Şu an yatağa girersen (~15 dk uykuya dalma) en dinç uyanacağın 90 dk'lık uyku döngüsü saatleri:\n\n");
                for (int cyc : new int[]{4, 5, 6}) {
                    Calendar w = (Calendar) c.clone();
                    w.add(Calendar.MINUTE, cyc * 90);
                    sb.append("• **").append(fmtHm(w)).append("** (").append(cyc).append(" döngü · ").append(cyc * 1.5).append(" saat)").append(cyc == 5 ? " ⭐ Önerilen" : "").append("\n");
                }
                return makeResult(sb.toString().trim());
            }
            Matcher mh = Pattern.compile("\\b([01]?\\d|2[0-3])(?::([0-5]\\d))?").matcher(low);
            int h = 7, m = 0;
            if (mh.find()) { h = Integer.parseInt(mh.group(1)); m = mh.group(2) != null ? Integer.parseInt(mh.group(2)) : 0; }
            Calendar wake = Calendar.getInstance();
            wake.set(Calendar.HOUR_OF_DAY, h); wake.set(Calendar.MINUTE, m);
            StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "😴 **%02d:%02d**'de dinç uyanmak için en ideal yatış saatlerin:\n\n", h, m));
            for (int cyc : new int[]{6, 5, 4}) {
                Calendar bed = (Calendar) wake.clone();
                bed.add(Calendar.MINUTE, -(cyc * 90 + 15));
                sb.append("• **").append(fmtHm(bed)).append("** (").append(cyc).append(" döngü · ").append(cyc * 1.5).append(" saat)").append(cyc == 5 ? " ⭐ İdeal" : "").append("\n");
            }
            return makeResult(sb.toString().trim());
        }

        // 26) Guided 4-7-8 / Box Breathing
        if (low.contains("nefes egzersizi") || low.contains("stres azalt") || low.contains("sakinles") || low.contains("panik azalt")) {
            return makeResult("🌬️ **4-7-8 Rahatlama Nefesi** (4 tur tekrarla):\n\n"
                    + "1. 👃 Burnundan **4 saniye** boyunca yavaşça nefes al.\n"
                    + "2. ⏸️ Nefesini **7 saniye** tut.\n"
                    + "3. 😮‍💨 Ağzından **8 saniye** boyunca sakince ver.\n\n"
                    + "💡 Nabzını düşürüp zihnini 2 dakikada sakinleştirir!");
        }

        // 27) Steps -> Calories & KM
        if (low.contains("adim") && (low.contains("kalori") || low.contains("km") || low.contains("mesafe"))) {
            double steps = extractFirstDouble(low);
            if (steps <= 0) steps = 10000;
            return makeResult(String.format(Locale.ROOT, "👟 **%,.0f adım** yaklaşık:\n• Mesafe: **%.2f km**\n• Yakılan Kalori: **~%.0f kcal**\n• Yürüyüş Süresi: ~%d dakika", steps, steps * 0.00076, steps * 0.04, (int) Math.round(steps / 100.0)));
        }

        // 28) Weight Log & History
        if ((low.contains("kilom ") || low.contains("kilo kaydet") || low.contains("kilo ekle")) && Pattern.compile("\\d").matcher(low).find()) {
            double kg = extractFirstDouble(low);
            if (kg >= 25 && kg <= 250) {
                getPref(ctx).edit().putFloat("last_weight_kg", (float) kg).apply();
                JSONArray wArr = getArr(ctx, "weight_log");
                wArr.put(new JSONObject().put("date", fmtDate(Calendar.getInstance())).put("kg", kg));
                saveArr(ctx, "weight_log", trimArr(wArr, 30));
                String diffTxt = "";
                if (wArr.length() >= 2) {
                    double prev = wArr.getJSONObject(wArr.length() - 2).optDouble("kg", kg);
                    double d = kg - prev;
                    diffTxt = String.format(Locale.ROOT, " (Öncekine göre: %+.1f kg)", d);
                }
                return makeResult(String.format(Locale.ROOT, "⚖️ Kilon kaydedildi: **%.1f kg**%s", kg, diffTxt));
            }
        }
        if (low.contains("kilo gecmisim") || low.contains("kilo takibim") || low.contains("kilo kayitlarim")) {
            JSONArray wArr = getArr(ctx, "weight_log");
            if (wArr.length() == 0) return makeResult("⚖️ Henüz kilo kaydın yok. \"Kilom 76.5 kaydet\" diyerek başlayabilirsin!");
            StringBuilder sb = new StringBuilder("⚖️ Son Kilo Kayıtların:\n\n");
            for (int i = Math.max(0, wArr.length() - 8); i < wArr.length(); i++) {
                JSONObject o = wArr.getJSONObject(i);
                sb.append("• ").append(o.optString("date")).append(": **").append(o.optDouble("kg")).append(" kg**\n");
            }
            return makeResult(sb.toString().trim());
        }

        // 29) Medication / Vitamin Taken Log
        if (low.contains("ilacimi ictim") || low.contains("ilac aldim") || low.contains("vitamin aldim") || low.contains("vitaminimi ictim")) {
            JSONArray mArr = getArr(ctx, "med_log");
            Calendar now = Calendar.getInstance();
            String lbl = low.contains("vitamin") ? "Vitamin / Takviye" : "İlaç";
            mArr.put(new JSONObject().put("date", fmtDate(now)).put("time", fmtHm(now)).put("label", lbl));
            saveArr(ctx, "med_log", trimArr(mArr, 30));
            return makeResult("💊 Kaydettim: **" + lbl + "** alındı (" + fmtDate(now) + " · " + fmtHm(now) + ").");
        }
        if (low.contains("ilac gecmisim") || low.contains("ilacimi ictim mi")) {
            JSONArray mArr = getArr(ctx, "med_log");
            if (mArr.length() == 0) return makeResult("💊 Henüz ilaç/vitamin kaydın yok.");
            StringBuilder sb = new StringBuilder("💊 Son İlaç & Vitamin Kayıtların:\n\n");
            for (int i = mArr.length() - 1; i >= Math.max(0, mArr.length() - 6); i--) {
                JSONObject o = mArr.getJSONObject(i);
                sb.append("• ").append(o.optString("date")).append(" ").append(o.optString("time")).append(" — ").append(o.optString("label")).append("\n");
            }
            return makeResult(sb.toString().trim());
        }

        // 30) 20-20-20 Eye Break Timer
        if (low.contains("goz molasi") || low.contains("ekran molasi") || low.contains("20 20 20")) {
            Calendar c = Calendar.getInstance(); c.add(Calendar.MINUTE, 20);
            JSONArray ps = new JSONArray().put(makeQuickAutoDelPlan("👀 Göz Molası (20-20-20)", "20 saniye boyunca 6 metre uzağa bak!", c));
            return makeResult("👀 **20 dk Göz Molası** alarmı kuruldu (" + fmtHm(c) + "). Süresi gelince 20 saniye uzağa bakarak gözlerini dinlendir!", ps, null);
        }
        return null;
    }

    // ==================== CATEGORY 3: PERSONAL BUDGET, EXPENSES, DEBTS & FINANCE CALCS (16) ====================
    private static JSONObject handleFinanceAndBudget(Context ctx, String msg, String low) throws Exception {
        // 31-35) Persistent Expense & Income Tracker
        if (low.contains("son harcamayi sil")) {
            JSONArray arr = getArr(ctx, "finance_log");
            if (arr.length() == 0) return makeResult("💰 Silinecek harcama kaydı yok.");
            JSONObject last = arr.getJSONObject(arr.length() - 1);
            JSONArray next = new JSONArray();
            for (int i = 0; i < arr.length() - 1; i++) next.put(arr.get(i));
            saveArr(ctx, "finance_log", next);
            return makeResult(String.format(Locale.ROOT, "🗑️ Son kayıt silindi: %.0f TL (%s)", last.optDouble("amount"), last.optString("note")));
        }
        if (low.contains("harcamalari sifirla") || low.contains("butceyi sifirla")) {
            saveArr(ctx, "finance_log", new JSONArray());
            return makeResult("🗑️ Tüm harcama ve gelir kayıtları sıfırlandı.");
        }
        if ((low.contains("aylik butcem") || low.contains("butce limiti")) && Pattern.compile("\\d").matcher(low).find()) {
            double lim = extractFirstDouble(low);
            if (lim > 0) {
                getPref(ctx).edit().putFloat("monthly_budget_tl", (float) lim).apply();
                return makeResult(String.format(Locale.ROOT, "💰 Aylık bütçe limitin **%,.0f TL** olarak kaydedildi!", lim));
            }
        }
        if ((low.contains("harcama ekle") || low.contains("gider ekle") || low.contains("harcadim") || low.contains("masraf ekle"))
                && Pattern.compile("\\d").matcher(low).find()) {
            double amt = extractFirstDouble(low);
            String note = msg.replaceAll("(?i)(harcama\\s*ekle|gider\\s*ekle|masraf\\s*ekle|harcad[ıi]m|\\d+(?:[.,]\\d+)?|tl|lira|₺)", " ").replaceAll("\\s+", " ").trim();
            if (note.isEmpty()) note = "Genel Harcama";
            JSONArray arr = getArr(ctx, "finance_log");
            arr.put(new JSONObject().put("date", fmtDate(Calendar.getInstance())).put("type", "expense").put("amount", amt).put("note", capitalizeTr(note)));
            saveArr(ctx, "finance_log", trimArr(arr, 150));
            double[] mf = computeMonthFinance(ctx);
            float lim = getPref(ctx).getFloat("monthly_budget_tl", 0f);
            String limTxt = lim > 0 ? String.format(Locale.ROOT, " · Kalan Bütçe: %,.0f TL", lim - mf[0]) : "";
            return makeResult(String.format(Locale.ROOT, "💸 Harcama kaydedildi: **%,.0f TL** (%s)\n📊 Bu ay toplam harcama: **%,.0f TL**%s", amt, capitalizeTr(note), mf[0], limTxt));
        }
        if ((low.contains("gelir ekle") || low.contains("maas ekle") || low.contains("kazandim")) && Pattern.compile("\\d").matcher(low).find()) {
            double amt = extractFirstDouble(low);
            String note = msg.replaceAll("(?i)(gelir\\s*ekle|maa[şs]\\s*ekle|kazand[ıi]m|\\d+(?:[.,]\\d+)?|tl|lira|₺)", " ").replaceAll("\\s+", " ").trim();
            if (note.isEmpty()) note = "Gelir";
            JSONArray arr = getArr(ctx, "finance_log");
            arr.put(new JSONObject().put("date", fmtDate(Calendar.getInstance())).put("type", "income").put("amount", amt).put("note", capitalizeTr(note)));
            saveArr(ctx, "finance_log", trimArr(arr, 150));
            double[] mf = computeMonthFinance(ctx);
            return makeResult(String.format(Locale.ROOT, "💵 Gelir kaydedildi: **+%,.0f TL** (%s)\n📊 Bu ay net bakiye: **%,.0f TL**", amt, capitalizeTr(note), mf[1] - mf[0]));
        }
        if (low.contains("harcamalarim") || low.contains("ne kadar harcadim") || low.contains("butce durumum") || low.contains("gider ozeti")) {
            JSONArray arr = getArr(ctx, "finance_log");
            double[] mf = computeMonthFinance(ctx);
            float lim = getPref(ctx).getFloat("monthly_budget_tl", 0f);
            StringBuilder sb = new StringBuilder("💰 Bu Ayki Bütçe & Harcama Özetin:\n\n");
            sb.append(String.format(Locale.ROOT, "• 💸 Toplam Harcama: **%,.0f TL**\n", mf[0]));
            sb.append(String.format(Locale.ROOT, "• 💵 Toplam Gelir: **%,.0f TL**\n", mf[1]));
            sb.append(String.format(Locale.ROOT, "• 📈 Net Durum: **%,.0f TL**\n", mf[1] - mf[0]));
            if (lim > 0) sb.append(String.format(Locale.ROOT, "• 🎯 Bütçe Limiti: %,.0f TL (Kalan: **%,.0f TL**)\n", lim, lim - mf[0]));
            if (arr.length() > 0) {
                sb.append("\nSon Kayıtlar:\n");
                for (int i = arr.length() - 1; i >= Math.max(0, arr.length() - 6); i--) {
                    JSONObject o = arr.getJSONObject(i);
                    sb.append("income".equals(o.optString("type")) ? "• ➕ " : "• ➖ ")
                            .append(String.format(Locale.ROOT, "%,.0f TL — %s (%s)\n", o.optDouble("amount"), o.optString("note"), o.optString("date")));
                }
            }
            return makeResult(sb.toString().trim());
        }

        // 36-38) Debt / Receivable Tracker
        if ((low.contains("borcum var") || low.contains("alacagim var")) && Pattern.compile("\\d").matcher(low).find()) {
            double amt = extractFirstDouble(low);
            boolean isOwedToMe = low.contains("alacagim");
            String person = msg.replaceAll("(?i)(borcum\\s*var|alaca[ğg][ıi]m\\s*var|\\d+(?:[.,]\\d+)?|tl|lira|₺|['’](?:e|a|ye|ya|ten|tan|den|dan))", " ")
                    .replaceAll("\\s+", " ").trim();
            if (person.isEmpty()) person = "Kişi";
            JSONArray dArr = getArr(ctx, "debts_log");
            dArr.put(new JSONObject().put("id", "d_" + System.currentTimeMillis()).put("person", capitalizeTr(person)).put("amount", amt).put("dir", isOwedToMe ? "in" : "out").put("date", fmtDate(Calendar.getInstance())));
            saveArr(ctx, "debts_log", trimArr(dArr, 80));
            return makeResult(String.format(Locale.ROOT, isOwedToMe ? "🤝 Alacak kaydedildi: **%s** → +%,.0f TL" : "🤝 Borç kaydedildi: **%s** → -%,.0f TL", capitalizeTr(person), amt));
        }
        if (low.contains("borclarim") || low.contains("alacaklarim") || low.contains("kimden alacagim") || low.contains("kime borcum")) {
            JSONArray dArr = getArr(ctx, "debts_log");
            if (dArr.length() == 0) return makeResult("🤝 Kayıtlı borç veya alacağın yok!");
            StringBuilder sb = new StringBuilder("🤝 Borç & Alacak Listen:\n\n");
            for (int i = 0; i < dArr.length(); i++) {
                JSONObject o = dArr.getJSONObject(i);
                sb.append("in".equals(o.optString("dir")) ? "• 🟢 Alacak: " : "• 🔴 Borç: ")
                        .append(o.optString("person")).append(" — **")
                        .append(String.format(Locale.ROOT, "%,.0f TL", o.optDouble("amount"))).append("**\n");
            }
            return makeResult(sb.toString().trim());
        }
        if ((low.contains("borcunu odedim") || low.contains("borcunu odedi") || low.contains("borcu kapandi")) && !low.contains("fatura")) {
            String target = foldTr(msg.replaceAll("(?i)(borcunu|[öo]dedim|[öo]dedi|borcu|kapand[ıi]|['’](?:[ıiuü]n|n[ıiuü]n))", " ")).trim();
            JSONArray dArr = getArr(ctx, "debts_log");
            JSONArray next = new JSONArray();
            List<String> settled = new ArrayList<>();
            for (int i = 0; i < dArr.length(); i++) {
                JSONObject o = dArr.getJSONObject(i);
                if (!target.isEmpty() && foldTr(o.optString("person")).contains(target)) settled.add(o.optString("person"));
                else next.put(o);
            }
            saveArr(ctx, "debts_log", next);
            return makeResult(settled.isEmpty() ? "🤝 Eşleşen borç/alacak kaydı bulunamadı." : ("✅ Kapandı: **" + String.join(", ", settled) + "**"));
        }

        // 39) KDV Calculator
        if (low.contains("kdv") && Pattern.compile("\\d").matcher(low).find()) {
            List<Double> ns = extractAllDoubles(low);
            double amt = ns.get(0);
            double rate = ns.size() >= 2 ? ns.get(1) : 20.0;
            if (low.contains("haric")) {
                double base = amt / (1.0 + rate / 100.0);
                return makeResult(String.format(Locale.ROOT, "🧾 **%,.2f TL** (%%%s KDV Hariç):\n• Matrah: **%,.2f TL**\n• KDV Tutarı: **%,.2f TL**", amt, trimZero(rate), base, amt - base));
            }
            double kdv = amt * rate / 100.0;
            return makeResult(String.format(Locale.ROOT, "🧾 **%,.2f TL** (+%%%s KDV Dahil):\n• KDV Tutarı: **%,.2f TL**\n• Toplam: **%,.2f TL**", amt, trimZero(rate), kdv, amt + kdv));
        }

        // 40) Discount Calculator
        if (low.contains("indirim") && Pattern.compile("\\d").matcher(low).find()) {
            List<Double> ns = extractAllDoubles(low);
            if (ns.size() >= 2) {
                double a = ns.get(0), b = ns.get(1);
                if (low.contains("yuzde kac")) {
                    double pct = a > 0 ? ((a - b) / a) * 100.0 : 0;
                    return makeResult(String.format(Locale.ROOT, "🏷️ %,.2f TL → %,.2f TL: **%%%.1f indirim** (Kazanç: %,.2f TL)", a, b, pct, a - b));
                }
                double disc = a * b / 100.0;
                return makeResult(String.format(Locale.ROOT, "🏷️ **%,.2f TL** %%%s indirimli:\n• İndirimli Fiyat: **%,.2f TL**\n• Kazancın: %,.2f TL", a, trimZero(b), a - disc, disc));
            }
        }

        // 41) Split Bill & Tip Calculator
        if ((low.contains("kisi basi") || low.contains("hesabi bol") || low.contains("bahsis")) && Pattern.compile("\\d").matcher(low).find()) {
            List<Double> ns = extractAllDoubles(low);
            if (ns.size() >= 2) {
                double total = ns.get(0), second = ns.get(1);
                if (low.contains("bahsis")) {
                    double tip = total * second / 100.0;
                    return makeResult(String.format(Locale.ROOT, "🍽️ **%,.2f TL** hesap + %%%s bahşiş:\n• Bahşiş: **%,.2f TL**\n• Toplam: **%,.2f TL**", total, trimZero(second), tip, total + tip));
                }
                int ppl = Math.max(1, (int) Math.round(second));
                return makeResult(String.format(Locale.ROOT, "🍽️ **%,.2f TL** / **%d kişi** = Kişi başı **%,.2f TL**", total, ppl, total / ppl));
            }
        }

        // 42) Loan Installment Calculator
        if ((low.contains("taksit") || low.contains("kredi hesap")) && Pattern.compile("\\d").matcher(low).find()) {
            List<Double> ns = extractAllDoubles(low);
            if (ns.size() >= 3) {
                double P = ns.get(0), months = ns.get(1), monthlyPct = ns.get(2);
                double r = monthlyPct / 100.0;
                double pmt = r > 0 ? (P * r * Math.pow(1 + r, months)) / (Math.pow(1 + r, months) - 1) : (P / months);
                return makeResult(String.format(Locale.ROOT, "🏦 Kredi Hesabı (%,.0f TL · %.0f ay · aylık %%%s):\n• Aylık Taksit: **%,.2f TL**\n• Toplam Geri Ödeme: **%,.2f TL**", P, months, trimZero(monthlyPct), pmt, pmt * months));
            }
        }

        // 43) Deposit / Interest Yield Calculator
        if ((low.contains("mevduat") || (low.contains("faiz") && low.contains("getiri"))) && Pattern.compile("\\d").matcher(low).find()) {
            List<Double> ns = extractAllDoubles(low);
            if (ns.size() >= 2) {
                double P = ns.get(0), annualPct = ns.get(1), days = ns.size() >= 3 ? ns.get(2) : 30.0;
                double gross = P * (annualPct / 100.0) * (days / 365.0);
                double net = gross * 0.925; // ~7.5% stopaj estimate
                return makeResult(String.format(Locale.ROOT, "📈 Mevduat Getirisi (%,.0f TL · %%%s yıllık · %.0f gün):\n• Brüt Getiri: **%,.2f TL**\n• Tahmini Net: **%,.2f TL**", P, trimZero(annualPct), days, gross, net));
            }
        }

        // 44) Fuel & Road Trip Cost
        if ((low.contains("yakit") || low.contains("yol masrafi") || low.contains("benzin")) && Pattern.compile("\\d").matcher(low).find()) {
            List<Double> ns = extractAllDoubles(low);
            if (ns.size() >= 2) {
                double km = ns.get(0), lPer100 = ns.get(1), price = ns.size() >= 3 ? ns.get(2) : 45.0;
                double liters = (km / 100.0) * lPer100;
                return makeResult(String.format(Locale.ROOT, "⛽ Yol Yakıt Hesabı (%.0f km · %.1f L/100km · %.1f TL/L):\n• Gerekli Yakıt: **%.1f Litre**\n• Tahmini Maliyet: **%,.0f TL**", km, lPer100, price, liters, liters * price));
            }
        }

        // 45) Electricity Cost (Watt × Hours)
        if ((low.contains("watt") || low.contains("kwh") || low.contains("elektrik")) && low.contains("yakar") && Pattern.compile("\\d").matcher(low).find()) {
            List<Double> ns = extractAllDoubles(low);
            if (ns.size() >= 2) {
                double w = ns.get(0), hrs = ns.get(1), unitTl = ns.size() >= 3 ? ns.get(2) : 2.6;
                double kwh = (w / 1000.0) * hrs;
                return makeResult(String.format(Locale.ROOT, "⚡ Elektrik Tüketimi (%.0f W × %.1f saat):\n• Tüketim: **%.2f kWh**\n• Tahmini Maliyet (~%.2f TL/kWh): **%.2f TL**", w, hrs, kwh, unitTl, kwh * unitTl));
            }
        }

        // 46) Salary / Hourly / Daily Converter
        if ((low.contains("saatlik kac") || (low.contains("gunluk") && low.contains("aylik kac")) || low.contains("maas hesap")) && Pattern.compile("\\d").matcher(low).find()) {
            double v = extractFirstDouble(low);
            if (low.contains("gunluk")) {
                return makeResult(String.format(Locale.ROOT, "💼 Günlük **%,.0f TL** kazanç:\n• Haftalık (5 gün): %,.0f TL\n• Aylık (22 iş günü): **%,.0f TL**\n• Aylık (30 gün): %,.0f TL", v, v * 5, v * 22, v * 30));
            }
            return makeResult(String.format(Locale.ROOT, "💼 Aylık **%,.0f TL** maaş:\n• Günlük (22 iş günü): **%,.0f TL**\n• Saatlik (176 saat): **%,.2f TL**\n• Yıllık: **%,.0f TL**", v, v / 22.0, v / 176.0, v * 12));
        }
        return null;
    }

    // ==================== CATEGORY 4: SHOPPING, NOTES, PARKING, WATCHLIST, READING, PACKING (14) ====================
    private static JSONObject handleListsNotesAndParking(Context ctx, String msg, String low) throws Exception {
        // 47-50) Shopping List
        if (low.contains("alisveris listesini temizle") || low.contains("market listesini temizle")) {
            saveArr(ctx, "shopping_list", new JSONArray());
            return makeResult("🛒 Alışveriş listen temizlendi.");
        }
        if ((low.contains("alisveris listesine") || low.contains("market listesine")) && (low.contains("ekle") || low.contains("yaz"))) {
            String raw = msg.replaceAll("(?i)(al[ıi][şs]veri[şs]\\s*listesine|market\\s*listesine|ekle\\w*|yaz\\w*|l[üu]tfen)", " ").trim();
            String[] items = raw.split("[,;]+|\\s+ve\\s+");
            JSONArray list = getArr(ctx, "shopping_list");
            int added = 0;
            for (String it : items) {
                String c = it.trim();
                if (c.length() >= 2) { list.put(capitalizeTr(c)); added++; }
            }
            saveArr(ctx, "shopping_list", trimArr(list, 80));
            return makeResult("🛒 Alışveriş listene **" + added + " ürün** eklendi! (Toplam " + list.length() + " ürün)");
        }
        if ((low.contains("alisveris listesinden") || low.contains("market listesinden")) && (low.contains("cikar") || low.contains("sil"))) {
            String trg = foldTr(msg.replaceAll("(?i)(al[ıi][şs]veri[şs]\\s*listesinden|market\\s*listesinden|[çc][ıi]kar\\w*|sil\\w*)", " ")).trim();
            return makeResult(removeFromSimpleList(ctx, "shopping_list", trg, "🛒 Alışveriş listenden çıkarıldı: "));
        }
        if (low.contains("alisveris listem") || low.contains("market listem") || low.contains("market listesinde neler")) {
            return makeResult(formatSimpleList(ctx, "shopping_list", "🛒 Alışveriş Listen", "\"Alışveriş listesine süt, yumurta ekle\" diyerek ürün ekleyebilirsin!"));
        }

        // 51-53) Quick Notebook
        if (low.contains("not defterini temizle") || low.contains("hizli notlari temizle")) {
            saveArr(ctx, "quick_notes", new JSONArray());
            return makeResult("🗑️ Hızlı not defterin temizlendi.");
        }
        if (low.contains("son notu sil")) {
            JSONArray arr = getArr(ctx, "quick_notes");
            if (arr.length() == 0) return makeResult("📝 Silinecek not yok.");
            JSONArray next = new JSONArray();
            for (int i = 0; i < arr.length() - 1; i++) next.put(arr.get(i));
            saveArr(ctx, "quick_notes", next);
            return makeResult("🗑️ Son hızlı not silindi.");
        }
        if (low.startsWith("not defterine") || low.startsWith("hizli not")) {
            String txt = msg.replaceAll("(?i)^(not\\s*defterine\\s*(?:yaz|ekle|kaydet)?|h[ıi]zl[ıi]\\s*not)\\s*[:\\-]?\\s*", "").trim();
            if (!txt.isEmpty()) {
                JSONArray arr = getArr(ctx, "quick_notes");
                arr.put(new JSONObject().put("date", fmtDate(Calendar.getInstance())).put("text", txt));
                saveArr(ctx, "quick_notes", trimArr(arr, 100));
                return makeResult("📝 Hızlı not kaydedildi: \"" + txt + "\"");
            }
        }
        if (low.contains("notlarimda ") && (low.contains("ara") || low.contains("bul"))) {
            String q = foldTr(msg.replaceAll("(?i)(notlar[ıi]mda|ara|bul)", " ")).trim();
            JSONArray arr = getArr(ctx, "quick_notes");
            StringBuilder sb = new StringBuilder("🔍 Notlarında \"" + q + "\" araması:\n\n");
            int cnt = 0;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if (foldTr(o.optString("text")).contains(q)) { cnt++; sb.append("• ").append(o.optString("text")).append(" (").append(o.optString("date")).append(")\n"); }
            }
            return makeResult(cnt == 0 ? "🔍 Eşleşen hızlı not bulunamadı." : sb.toString().trim());
        }
        if (low.contains("not defterim") || low.contains("hizli notlarim")) {
            JSONArray arr = getArr(ctx, "quick_notes");
            if (arr.length() == 0) return makeResult("📝 Not defterin boş. \"Hızlı not: ...\" diyerek not kaydedebilirsin!");
            StringBuilder sb = new StringBuilder("📝 Hızlı Not Defterin (" + arr.length() + "):\n\n");
            for (int i = arr.length() - 1; i >= Math.max(0, arr.length() - 10); i--) {
                JSONObject o = arr.getJSONObject(i);
                sb.append("• ").append(o.optString("text")).append(" (").append(o.optString("date")).append(")\n");
            }
            return makeResult(sb.toString().trim());
        }

        // 54) Parking Spot Saver & Recall
        if (low.contains("park ettim") || low.contains("park yerimi kaydet")) {
            String spot = msg.replaceAll("(?i)(arabay[ıi]|arac[ıi]|park\\s*ettim|park\\s*yerimi\\s*kaydet\\w*|buraya)", " ").replaceAll("\\s+", " ").trim();
            if (spot.isEmpty()) spot = msg.trim();
            String ts = fmtDate(Calendar.getInstance()) + " " + fmtHm(Calendar.getInstance());
            getPref(ctx).edit().putString("parking_spot", spot + " (" + ts + ")").apply();
            return makeResult("🅿️ Park yerini kaydettim: **" + spot + "** (" + ts + "). İstediğinde \"arabayı nereye park ettim\" diye sorabilirsin!");
        }
        if (low.contains("nereye park ettim") || low.contains("park yerim") || low.contains("arabam nerede")) {
            String spot = getPref(ctx).getString("parking_spot", "");
            return makeResult(spot.isEmpty() ? "🅿️ Kayıtlı park yeri yok. \"Arabayı B2 mavi sütuna park ettim\" dersen kaydederim!" : ("🅿️ Son kayıtlı park yerin: **" + spot + "**"));
        }

        // 55-56) Watchlist (Movies / Series)
        if ((low.contains("izleme listesine") || low.contains("izleneceklere")) && (low.contains("ekle") || low.contains("yaz"))) {
            String item = msg.replaceAll("(?i)(izleme\\s*listesine|izleneceklere|ekle\\w*|yaz\\w*)", " ").trim();
            if (!item.isEmpty()) {
                JSONArray arr = getArr(ctx, "watchlist");
                arr.put(capitalizeTr(item));
                saveArr(ctx, "watchlist", trimArr(arr, 60));
                return makeResult("🎬 İzleme listene eklendi: **" + capitalizeTr(item) + "**");
            }
        }
        if (low.contains("izleme listem") || low.contains("izlenecekler")) {
            return makeResult(formatSimpleList(ctx, "watchlist", "🎬 İzleme Listen", "\"İzleme listesine Interstellar ekle\" diyebilirsin!"));
        }

        // 57) Reading List (Books)
        if ((low.contains("okuma listesine") || low.contains("kitap listesine")) && (low.contains("ekle") || low.contains("yaz"))) {
            String item = msg.replaceAll("(?i)(okuma\\s*listesine|kitap\\s*listesine|ekle\\w*|yaz\\w*)", " ").trim();
            if (!item.isEmpty()) {
                JSONArray arr = getArr(ctx, "reading_list");
                arr.put(capitalizeTr(item));
                saveArr(ctx, "reading_list", trimArr(arr, 60));
                return makeResult("📚 Okuma listene eklendi: **" + capitalizeTr(item) + "**");
            }
        }
        if (low.contains("okuma listem") || low.contains("kitap listem")) {
            return makeResult(formatSimpleList(ctx, "reading_list", "📚 Okuma Listen", "\"Okuma listesine 1984 ekle\" diyebilirsin!"));
        }

        // 58) Travel / Camping Packing Checklist
        if (low.contains("valiz listesi") || low.contains("seyahat listesi") || low.contains("seyahat kontrol")) {
            return makeResult("🧳 Seyahat & Valiz Kontrol Listesi:\n• 🪪 Kimlik / Pasaport / Bilet / Kartlar\n• 🔌 Şarj aleti, Powerbank, Kulaklık\n• 👕 Kıyafet, İç çamaşırı, Çorap, Pijama\n• 🧴 Diş fırçası, Macun, Deodorant, Güneş kremi\n• 💊 Kişisel ilaçlar & Yara bandı");
        }
        if (low.contains("kamp listesi")) {
            return makeResult("⛺ Kamp Malzeme Kontrol Listesi:\n• ⛺ Çadır, Mat, Uyku tulumu\n• 🔦 Kafa feneri + Yedek pil + Powerbank\n• 🔥 Çakmak, Kamp ocağı, Termos, Su matarası\n• 🧥 Polar/Yağmurluk, Çöp poşeti, İlk yardım çantası");
        }

        // 59) Gift Ideas List
        if (low.contains("hediye fikri ekle")) {
            String item = msg.replaceAll("(?i)hediye\\s*fikri\\s*ekle\\s*[:\\-]?\\s*", "").trim();
            if (!item.isEmpty()) {
                JSONArray arr = getArr(ctx, "gift_ideas");
                arr.put(capitalizeTr(item));
                saveArr(ctx, "gift_ideas", trimArr(arr, 50));
                return makeResult("🎁 Hediye fikirlerine eklendi: **" + capitalizeTr(item) + "**");
            }
        }
        if (low.contains("hediye fikirleri")) {
            return makeResult(formatSimpleList(ctx, "gift_ideas", "🎁 Hediye Fikirlerin", "\"Hediye fikri ekle: Akıllı saat kayışı\" diyebilirsin!"));
        }

        // 60) Bookmarks / Saved Links
        if (low.startsWith("link kaydet") || low.startsWith("yer imi ekle")) {
            String item = msg.replaceAll("(?i)^(link\\s*kaydet|yer\\s*imi\\s*ekle)\\s*[:\\-]?\\s*", "").trim();
            if (!item.isEmpty()) {
                JSONArray arr = getArr(ctx, "bookmarks");
                arr.put(item);
                saveArr(ctx, "bookmarks", trimArr(arr, 50));
                return makeResult("🔗 Link kaydedildi: " + item);
            }
        }
        if (low.contains("kayitli linklerim") || low.contains("yer imlerim")) {
            return makeResult(formatSimpleList(ctx, "bookmarks", "🔗 Kayıtlı Linklerin", "\"Link kaydet https://...\" diyebilirsin!"));
        }
        return null;
    }

    // ==================== CATEGORY 5: HABIT STREAKS, JOURNAL, MOOD, GRATITUDE & GOALS (10) ====================
    private static JSONObject handleHabitsJournalAndMood(Context ctx, String msg, String low) throws Exception {
        String today = fmtDate(Calendar.getInstance());
        // 61-63) Habit Streak ("zincir ekle spor", "zinciri kırma kitap", "zincirlerim")
        if ((low.contains("zincir ekle") || low.contains("zinciri kirma") || low.contains("aliskanlik ekle")) && !low.contains("hatirlat")) {
            String name = msg.replaceAll("(?i)(zincir\\s*ekle|zinciri\\s*k[ıi]rma|al[ıi][şs]kanl[ıi]k\\s*ekle|bug[üu]n|yapt[ıi]m)", " ").replaceAll("\\s+", " ").trim();
            if (name.isEmpty()) return makeResult("🔥 Hangi alışkanlık için zincir başlatalım? (Örn: \"Zincir ekle kitap okumak\")");
            JSONArray arr = getArr(ctx, "habits");
            String nf = foldTr(name);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if (foldTr(o.optString("name")).equals(nf)) {
                    if (today.equals(o.optString("lastDate"))) {
                        return makeResult("🔥 **" + o.optString("name") + "** bugün zaten işaretlendi! Mevcut zincir: **" + o.optInt("streak", 1) + " gün**.");
                    }
                    int nextSt = o.optInt("streak", 0) + 1;
                    o.put("streak", nextSt); o.put("lastDate", today);
                    saveArr(ctx, "habits", arr);
                    return makeResult("🔥 Harika! **" + o.optString("name") + "** zincirin **" + nextSt + " güne** çıktı!");
                }
            }
            arr.put(new JSONObject().put("name", capitalizeTr(name)).put("streak", 1).put("lastDate", today));
            saveArr(ctx, "habits", trimArr(arr, 30));
            return makeResult("🔥 Yeni alışkanlık zinciri başlatıldı: **" + capitalizeTr(name) + "** (1. gün)!");
        }
        if (low.contains("zincirlerim") || low.contains("aliskanlik zincirim") || low.contains("streak durumum")) {
            JSONArray arr = getArr(ctx, "habits");
            if (arr.length() == 0) return makeResult("🔥 Henüz alışkanlık zincirin yok. \"Zincir ekle spor\" diyerek başlat!");
            StringBuilder sb = new StringBuilder("🔥 Alışkanlık Zincirlerin:\n\n");
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                sb.append("• **").append(o.optString("name")).append("** — ").append(o.optInt("streak", 1)).append(" gün")
                        .append(today.equals(o.optString("lastDate")) ? " ✅" : " ⏳").append("\n");
            }
            return makeResult(sb.toString().trim());
        }
        if (low.contains("zincirini sil") || low.contains("zinciri sil")) {
            String trg = foldTr(msg.replaceAll("(?i)(zincirini|zinciri|sil\\w*)", " ")).trim();
            JSONArray arr = getArr(ctx, "habits");
            JSONArray next = new JSONArray();
            boolean rem = false;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if (!trg.isEmpty() && foldTr(o.optString("name")).contains(trg)) rem = true;
                else next.put(o);
            }
            saveArr(ctx, "habits", next);
            return makeResult(rem ? "🗑️ Alışkanlık zinciri silindi." : "🔥 Eşleşen zincir bulunamadı.");
        }

        // 64-65) Daily Journal
        if (low.startsWith("gunluk yaz") || low.startsWith("gunlugume ekle") || low.startsWith("gunlugume yaz")) {
            String entry = msg.replaceAll("(?i)^(g[üu]nl[üu]k\\s*yaz|g[üu]nl[üu][ğg][üu]me\\s*(?:ekle|yaz))\\s*[:\\-]?\\s*", "").trim();
            if (!entry.isEmpty()) {
                JSONArray arr = getArr(ctx, "journal");
                arr.put(new JSONObject().put("date", today).put("time", fmtHm(Calendar.getInstance())).put("text", entry));
                saveArr(ctx, "journal", trimArr(arr, 80));
                return makeResult("📔 Günlüğüne kaydedildi (" + today + ").");
            }
        }
        if (low.contains("gunlugumu oku") || low.contains("son gunluklerim")) {
            JSONArray arr = getArr(ctx, "journal");
            if (arr.length() == 0) return makeResult("📔 Günlüğün henüz boş. \"Günlük yaz: ...\" diyerek ilk kaydını ekleyebilirsin!");
            StringBuilder sb = new StringBuilder("📔 Son Günlük Kayıtların:\n\n");
            for (int i = arr.length() - 1; i >= Math.max(0, arr.length() - 6); i--) {
                JSONObject o = arr.getJSONObject(i);
                sb.append("• **").append(o.optString("date")).append(" ").append(o.optString("time")).append(":** ").append(o.optString("text")).append("\n");
            }
            return makeResult(sb.toString().trim());
        }

        // 66-67) Mood Tracker
        if (low.startsWith("modum ") || low.startsWith("ruh halim ") || low.contains("hissediyorum")) {
            String mood = msg.replaceAll("(?i)(modum|ruh\\s*halim|bug[üu]n|kendimi|hissediyorum)", " ").replaceAll("\\s+", " ").trim();
            if (!mood.isEmpty() && mood.length() <= 40) {
                JSONArray arr = getArr(ctx, "mood_log");
                arr.put(new JSONObject().put("date", today).put("mood", capitalizeTr(mood)));
                saveArr(ctx, "mood_log", trimArr(arr, 60));
                return makeResult("😊 Ruh halin kaydedildi: **" + capitalizeTr(mood) + "** (" + today + ").");
            }
        }
        if (low.contains("ruh hali gecmisim") || low.contains("mod takibim") || low.contains("mod gecmisim")) {
            JSONArray arr = getArr(ctx, "mood_log");
            if (arr.length() == 0) return makeResult("😊 Henüz ruh hali kaydın yok. \"Modum harika\" veya \"Bugün yorgun hissediyorum\" diyebilirsin!");
            StringBuilder sb = new StringBuilder("😊 Son Ruh Hali Kayıtların:\n\n");
            for (int i = arr.length() - 1; i >= Math.max(0, arr.length() - 8); i--) {
                JSONObject o = arr.getJSONObject(i);
                sb.append("• ").append(o.optString("date")).append(": **").append(o.optString("mood")).append("**\n");
            }
            return makeResult(sb.toString().trim());
        }

        // 68) Gratitude Log
        if (low.startsWith("sukur ekle") || low.startsWith("minnet ekle")) {
            String txt = msg.replaceAll("(?i)^([şs][üu]k[üu]r\\s*ekle|minnet\\s*ekle)\\s*[:\\-]?\\s*", "").trim();
            if (!txt.isEmpty()) {
                JSONArray arr = getArr(ctx, "gratitude");
                arr.put(today + ": " + txt);
                saveArr(ctx, "gratitude", trimArr(arr, 60));
                return makeResult("🙏 Şükür günlüğüne eklendi: \"" + txt + "\"");
            }
        }
        if (low.contains("sukur listem") || low.contains("minnet listem")) {
            return makeResult(formatSimpleList(ctx, "gratitude", "🙏 Şükür & Minnet Listem", "\"Şükür ekle: Sağlıklı ve huzurlu bir gün\" diyebilirsin!"));
        }

        // 69-70) Personal Goals
        if (low.startsWith("hedef ekle") || low.startsWith("yeni hedef")) {
            String txt = msg.replaceAll("(?i)^(hedef\\s*ekle|yeni\\s*hedef)\\s*[:\\-]?\\s*", "").trim();
            if (!txt.isEmpty()) {
                JSONArray arr = getArr(ctx, "goals");
                arr.put(capitalizeTr(txt));
                saveArr(ctx, "goals", trimArr(arr, 40));
                return makeResult("🎯 Hedeflerine eklendi: **" + capitalizeTr(txt) + "**");
            }
        }
        if (low.contains("hedeflerim neler") || low.equals("hedeflerim")) {
            return makeResult(formatSimpleList(ctx, "goals", "🎯 Kişisel Hedeflerin", "\"Hedef ekle: Bu ay 3 kitap bitirmek\" diyebilirsin!"));
        }
        if (low.contains("hedefleri temizle")) {
            saveArr(ctx, "goals", new JSONArray());
            return makeResult("🗑️ Hedef listesi temizlendi.");
        }
        return null;
    }

    // ==================== CATEGORY 6: CALENDAR, PRAYER TIMES, HOLIDAYS & WORLD CLOCKS (12) ====================
    private static JSONObject handleCalendarPrayerAndWorldTime(Context ctx, String msg, String low) throws Exception {
        Calendar now = Calendar.getInstance();

        // 71) Today info / day of year / week number
        if (low.contains("bugun gunlerden ne") || low.contains("bugun ayin kaci") || low.contains("yilin kacinci gunu") || low.contains("kacinci haftadayiz")) {
            int doy = now.get(Calendar.DAY_OF_YEAR);
            int maxD = now.getActualMaximum(Calendar.DAY_OF_YEAR);
            int wk = now.get(Calendar.WEEK_OF_YEAR);
            return makeResult("📅 Bugün: **" + now.get(Calendar.DAY_OF_MONTH) + " " + TR_MONTHS[now.get(Calendar.MONTH)] + " "
                    + now.get(Calendar.YEAR) + ", " + TR_DAYS[now.get(Calendar.DAY_OF_WEEK) - 1] + "**\n"
                    + "• Yılın **" + doy + ". günü** (Yıl sonuna " + (maxD - doy) + " gün kaldı)\n"
                    + "• Yılın **" + wk + ". haftası**");
        }

        // 72) Countdown to specific date or New Year / YKS
        if (low.contains("kac gun kaldi") || low.contains("kac gun var")) {
            if (low.contains("yilbasi") || low.contains("yeni yil")) {
                Calendar ny = Calendar.getInstance();
                ny.set(now.get(Calendar.YEAR) + 1, Calendar.JANUARY, 1, 0, 0, 0);
                long d = daysBetween(now, ny);
                return makeResult("🎆 Yeni yıla (" + (now.get(Calendar.YEAR) + 1) + ") **" + d + " gün** kaldı!");
            }
            if (low.contains("dogum gunume")) {
                String bday = M11TrackerStore.getMemoryValue(ctx, "birthday");
                if (!bday.isEmpty()) {
                    Calendar bc = parseSimpleTrDate(bday, true);
                    if (bc != null) return makeResult("🎂 Doğum gününe (" + bday + ") **" + daysBetween(now, bc) + " gün** kaldı!");
                }
                return makeResult("🎂 Önce \"Doğum günüm 15 Mayıs\" diyerek tarihini öğret, her sorduğunda geri sayayım!");
            }
            Calendar target = parseSimpleTrDate(msg, true);
            if (target != null) {
                long d = daysBetween(now, target);
                return makeResult("⏳ **" + target.get(Calendar.DAY_OF_MONTH) + " " + TR_MONTHS[target.get(Calendar.MONTH)] + " " + target.get(Calendar.YEAR) + "** tarihine **" + d + " gün** kaldı!");
            }
        }

        // 74) X days from now
        if (low.contains("gun sonra") && (low.contains("hangi gun") || low.contains("tarih ne") || low.contains("ne zaman"))) {
            int n = (int) Math.round(extractFirstDouble(low));
            if (n > 0 && n <= 36500) {
                Calendar c = (Calendar) now.clone();
                c.add(Calendar.DAY_OF_YEAR, n);
                return makeResult("📅 **" + n + " gün sonra:** " + c.get(Calendar.DAY_OF_MONTH) + " " + TR_MONTHS[c.get(Calendar.MONTH)] + " "
                        + c.get(Calendar.YEAR) + ", **" + TR_DAYS[c.get(Calendar.DAY_OF_WEEK) - 1] + "**");
            }
        }

        // 75) Age & Zodiac calculator
        if (low.contains("kac yasindayim") || low.contains("burcu ne") || low.contains("burcum ne")) {
            Calendar bc = parseSimpleTrDate(msg, false);
            if (bc != null) {
                int mon = bc.get(Calendar.MONTH) + 1, day = bc.get(Calendar.DAY_OF_MONTH);
                String zodiac = getTurkishZodiac(day, mon);
                if (low.contains("burc")) return makeResult("♈ " + day + " " + TR_MONTHS[mon - 1] + " burcu: **" + zodiac + "**");
                int age = now.get(Calendar.YEAR) - bc.get(Calendar.YEAR);
                if (now.get(Calendar.DAY_OF_YEAR) < bc.get(Calendar.DAY_OF_YEAR)) age--;
                return makeResult("🎂 Yaşın: **" + age + "** · Burcun: **" + zodiac + "**");
            }
        }

        // 76) Official Turkey Holidays
        if (low.contains("resmi tatil")) {
            int y = now.get(Calendar.YEAR);
            return makeResult("🇹🇷 Türkiye Resmi Tatilleri (" + y + "):\n"
                    + "• 1 Ocak — Yılbaşı\n"
                    + "• 23 Nisan — Ulusal Egemenlik ve Çocuk Bayramı\n"
                    + "• 1 Mayıs — Emek ve Dayanışma Günü\n"
                    + "• 19 Mayıs — Atatürk'ü Anma, Gençlik ve Spor Bayramı\n"
                    + "• 15 Temmuz — Demokrasi ve Millî Birlik Günü\n"
                    + "• 30 Ağustos — Zafer Bayramı\n"
                    + "• 29 Ekim — Cumhuriyet Bayramı\n"
                    + "• + Ramazan ve Kurban Bayramı (Hicri takvime göre)");
        }

        // 77) Live Prayer Times (Aladhan API — respects learned city default!)
        if (low.contains("namaz vakit") || low.contains("ezan vakit") || low.contains("ezani kacta")
                || low.contains("iftar kacta") || low.contains("iftara kac") || low.contains("sahur kacta") || low.contains("imsak kacta")) {
            if (!OtaUpdateManager.isOnline(ctx)) return makeResult("📵 Canlı namaz vakitleri için internet bağlantısı gerekir.");
            String city = msg.replaceAll("(?i)(namaz\\s*vakit\\w*|ezan\\s*vakit\\w*|ak[şs]am|sabah|[öo][ğg]le|ikindi|yats[ıi]|ezan[ıi]|iftar\\w*|sahur\\w*|imsak\\w*|ka[çc]ta|ka[çc]\\s*saat|var|bug[üu]n|yar[ıi]n|nedir|s[öo]yle|g[öo]ster)", " ")
                    .replaceAll("(?i)['’]?(da|de|ta|te)\\b", "").replaceAll("[?!.,]+", " ").replaceAll("\\s+", " ").trim();
            if (city.isEmpty()) {
                String savedCity = M11TrackerStore.getMemoryValue(ctx, "city");
                city = !savedCity.isEmpty() ? savedCity : "Istanbul";
            }
            return makeResult(fetchPrayerTimes(city));
        }

        // 78-79) World Clocks & Timezone Diff
        if (low.contains("saat kac") || low.contains("saati kac") || low.contains("saat farki")) {
            for (Map.Entry<String, String[]> e : WORLD_ZONES.entrySet()) {
                if (low.contains(e.getKey())) {
                    TimeZone tz = TimeZone.getTimeZone(e.getValue()[1]);
                    SimpleDateFormat sdf = new SimpleDateFormat("HH:mm (dd MMM EEEE)", new Locale("tr", "TR"));
                    sdf.setTimeZone(tz);
                    int diffH = (tz.getOffset(System.currentTimeMillis()) - TimeZone.getDefault().getOffset(System.currentTimeMillis())) / 3600000;
                    String diffStr = diffH == 0 ? "Türkiye ile aynı saat" : (diffH > 0 ? ("Türkiye'den +" + diffH + " saat ileri") : ("Türkiye'den " + diffH + " saat geri"));
                    return makeResult("🌍 **" + e.getValue()[0] + ":** " + sdf.format(new Date()) + "\n• " + diffStr);
                }
            }
        }

        // 80) Leap Year
        if (low.contains("artik yil mi")) {
            int y = (int) Math.round(extractFirstDouble(low));
            if (y <= 0) y = now.get(Calendar.YEAR);
            boolean leap = (y % 4 == 0 && y % 100 != 0) || (y % 400 == 0);
            return makeResult("📅 **" + y + "** yılı " + (leap ? "**artık yıldır** (Şubat 29 gün · 366 gün)." : "artık yıl değildir (365 gün)."));
        }

        // 82) Workdays in current month
        if (low.contains("kac is gunu") || low.contains("mesai gunu")) {
            Calendar c = Calendar.getInstance();
            c.set(Calendar.DAY_OF_MONTH, 1);
            int max = c.getActualMaximum(Calendar.DAY_OF_MONTH);
            int workdays = 0;
            for (int d = 1; d <= max; d++) {
                c.set(Calendar.DAY_OF_MONTH, d);
                int dow = c.get(Calendar.DAY_OF_WEEK);
                if (dow != Calendar.SATURDAY && dow != Calendar.SUNDAY) workdays++;
            }
            return makeResult("💼 **" + TR_MONTHS[now.get(Calendar.MONTH)] + " " + now.get(Calendar.YEAR) + "** ayında toplam **" + workdays + " hafta içi iş günü** var.");
        }
        return null;
    }

    private static String fetchPrayerTimes(String city) {
        try {
            String url = "https://api.aladhan.com/v1/timingsByCity?city=" + URLEncoder.encode(city, "UTF-8") + "&country=Turkey&method=13";
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000); c.setReadTimeout(9000);
            if (c.getResponseCode() != 200) throw new RuntimeException("HTTP " + c.getResponseCode());
            StringBuilder raw = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String line; while ((line = br.readLine()) != null) raw.append(line);
            }
            c.disconnect();
            JSONObject t = new JSONObject(raw.toString()).getJSONObject("data").getJSONObject("timings");
            return "🕌 **" + capitalizeTr(city) + " Bugünkü Namaz Vakitleri (Diyanet):**\n\n"
                    + "• İmsak: **" + t.optString("Fajr") + "**\n"
                    + "• Güneş: **" + t.optString("Sunrise") + "**\n"
                    + "• Öğle: **" + t.optString("Dhuhr") + "**\n"
                    + "• İkindi: **" + t.optString("Asr") + "**\n"
                    + "• Akşam (İftar): **" + t.optString("Maghrib") + "**\n"
                    + "• Yatsı: **" + t.optString("Isha") + "**";
        } catch (Exception e) {
            return "🕌 \"" + city + "\" için namaz vakitleri şu an alınamadı.";
        }
    }

    // ==================== CATEGORY 7: SECURITY, TEXT, CODE, VALIDATORS & CONVERTERS (14) ====================
    private static JSONObject handleSecurityTextAndConverters(String msg, String low) {
        // 83) Strong Password & PIN Generator
        if (low.contains("sifre uret") || low.contains("sifre olustur") || low.contains("parola uret") || low.contains("pin kodu uret")) {
            if (low.contains("pin")) {
                int len = (int) Math.round(extractFirstDouble(low));
                if (len < 4 || len > 12) len = 6;
                StringBuilder pin = new StringBuilder();
                for (int i = 0; i < len; i++) pin.append(RNG.nextInt(10));
                return makeResult("🔢 " + len + " Haneli Rastgele PIN:\n`" + pin + "`");
            }
            int len = (int) Math.round(extractFirstDouble(low));
            if (len < 8 || len > 40) len = 16;
            String chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%&*?";
            StringBuilder pw = new StringBuilder();
            for (int i = 0; i < len; i++) pw.append(chars.charAt(RNG.nextInt(chars.length())));
            return makeResult("🔐 " + len + " Karakterli Güçlü Şifre:\n`" + pw + "`\n(Tamamen cihazında çevrimdışı üretildi!)");
        }

        // 84) Word / Character / Reading Time Counter
        if (low.startsWith("kelime say") || low.startsWith("kac kelime") || low.startsWith("kac karakter")) {
            String payload = msg.replaceAll("(?i)^(kelime\\s*say|ka[çc]\\s*kelime|ka[çc]\\s*karakter)\\s*[:\\-]?\\s*", "").trim();
            if (!payload.isEmpty()) {
                int words = payload.split("\\s+").length;
                int chars = payload.length();
                int noSp = payload.replaceAll("\\s+", "").length();
                return makeResult("📝 Metin Analizi:\n• Kelime: **" + words + "**\n• Karakter: **" + chars + "** (Boşluksuz: " + noSp + ")\n• Tahmini Okuma: ~" + Math.max(1, (int) Math.ceil(words / 200.0)) + " dk");
            }
        }

        // 85-86) Case & Reverse Text
        if (low.startsWith("buyuk harf yap") || low.startsWith("kucuk harf yap") || low.startsWith("ters cevir")) {
            String payload = msg.replaceAll("(?i)^(b[üu]y[üu]k\\s*harf\\s*yap|k[üu][çc][üu]k\\s*harf\\s*yap|ters\\s*[çc]evir)\\s*[:\\-]?\\s*", "").trim();
            if (!payload.isEmpty()) {
                if (low.startsWith("buyuk")) return makeResult("🔠 " + payload.toUpperCase(new Locale("tr", "TR")));
                if (low.startsWith("kucuk")) return makeResult("🔡 " + payload.toLowerCase(new Locale("tr", "TR")));
                return makeResult("🔄 " + new StringBuilder(payload).reverse());
            }
        }

        // 87) Morse Code Encode / Decode
        if (low.startsWith("mors kodu") || low.startsWith("mors cevir")) {
            String payload = foldTr(msg.replaceAll("(?i)^(mors\\s*kodu|mors\\s*[çc]evir)\\s*[:\\-]?\\s*", "").trim()).toUpperCase(Locale.ROOT);
            StringBuilder sb = new StringBuilder();
            for (char ch : payload.toCharArray()) {
                if (ch == ' ') sb.append(" / ");
                else if (MORSE_ENC.containsKey(ch)) sb.append(MORSE_ENC.get(ch)).append(" ");
            }
            if (sb.length() > 0) return makeResult("📡 Mors Kodu:\n`" + sb.toString().trim() + "`");
        }
        if (low.startsWith("mors coz")) {
            String payload = msg.replaceAll("(?i)^mors\\s*[çc][öo]z\\s*[:\\-]?\\s*", "").trim();
            StringBuilder sb = new StringBuilder();
            for (String tok : payload.split("\\s+")) {
                if ("/".equals(tok)) sb.append(' ');
                else if (MORSE_DEC.containsKey(tok)) sb.append(MORSE_DEC.get(tok));
            }
            if (sb.length() > 0) return makeResult("📡 Çözülen Metin: **" + sb + "**");
        }

        // 88) Roman Numerals
        if (low.contains("roma rakami")) {
            int n = (int) Math.round(extractFirstDouble(low));
            if (n >= 1 && n <= 3999) return makeResult("🏛️ **" + n + "** = **" + toRoman(n) + "**");
        }

        // 89) Binary / Hex / Decimal Converter
        if (low.contains("binary kac") || low.contains("ikilik kac")) {
            long n = Math.round(extractFirstDouble(low));
            return makeResult("💻 **" + n + "** (Binary): `" + Long.toBinaryString(n) + "`");
        }
        if (low.contains("hex kac") || low.contains("onaltilik kac")) {
            long n = Math.round(extractFirstDouble(low));
            return makeResult("💻 **" + n + "** (HEX): `0x" + Long.toHexString(n).toUpperCase(Locale.ROOT) + "`");
        }
        if (low.contains("decimal kac")) {
            Matcher mBin = Pattern.compile("\\b([01]{2,32})\\b").matcher(low);
            if (mBin.find()) return makeResult("💻 `" + mBin.group(1) + "` (Decimal): **" + Long.parseLong(mBin.group(1), 2) + "**");
        }

        // 90) HEX <-> RGB Color Converter
        Matcher mHex = Pattern.compile("#([0-9a-fA-F]{6})").matcher(msg);
        if (mHex.find() && low.contains("rgb")) {
            String hx = mHex.group(1);
            int r = Integer.parseInt(hx.substring(0, 2), 16);
            int g = Integer.parseInt(hx.substring(2, 4), 16);
            int b = Integer.parseInt(hx.substring(4, 6), 16);
            return makeResult("🎨 `#" + hx.toUpperCase(Locale.ROOT) + "` = **rgb(" + r + ", " + g + ", " + b + ")**");
        }
        if (low.contains("rgb") && low.contains("hex")) {
            List<Double> ns = extractAllDoubles(low);
            if (ns.size() >= 3) {
                int r = Math.min(255, Math.max(0, ns.get(0).intValue()));
                int g = Math.min(255, Math.max(0, ns.get(1).intValue()));
                int b = Math.min(255, Math.max(0, ns.get(2).intValue()));
                return makeResult(String.format(Locale.ROOT, "🎨 rgb(%d, %d, %d) = **`#%02X%02X%02X`**", r, g, b, r, g, b));
            }
        }

        // 91) TC Kimlik No Algorithmic Check
        if (low.contains("tc dogrula") || low.contains("tckn dogrula") || low.contains("tc kimlik dogrula")) {
            Matcher mTc = Pattern.compile("\\b(\\d{11})\\b").matcher(msg);
            if (mTc.find()) {
                String tc = mTc.group(1);
                boolean ok = isValidTckn(tc);
                return makeResult(ok ? ("✅ `" + tc + "` algoritma kontrolünden **GEÇTİ** (Geçerli TC formatı).")
                        : ("❌ `" + tc + "` TC Kimlik algoritma kontrolünden **GEÇMEDİ** (Hatalı numara)."));
            }
        }

        // 92) TR IBAN Mod-97 Validator
        if (low.contains("iban dogrula") || low.contains("iban kontrol")) {
            String clean = msg.replaceAll("(?i).*?(TR[0-9\\s]{20,32}).*", "$1").replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
            if (clean.startsWith("TR") && clean.length() == 26 && clean.substring(2).matches("\\d{24}")) {
                String rearr = clean.substring(4) + "2927" + clean.substring(2, 4); // T=29, R=27
                boolean ok = new BigInteger(rearr).mod(BigInteger.valueOf(97)).intValue() == 1;
                return makeResult(ok ? ("✅ TR IBAN mod-97 doğrulamasından **GEÇTİ** (Geçerli IBAN).")
                        : ("❌ Bu TR IBAN hatalı — rakamları tekrar kontrol et!"));
            }
            return makeResult("⚠️ Geçerli bir 26 haneli TR IBAN yaz (örn: \"IBAN doğrula TR...\").");
        }

        // 93) Data Size Converter (KB/MB/GB/TB)
        Matcher mData = Pattern.compile("\\b(\\d+(?:[.,]\\d+)?)\\s*(kb|mb|gb|tb)\\s*kac\\s*(kb|mb|gb|tb)\\b").matcher(low);
        if (mData.find()) {
            double v = Double.parseDouble(mData.group(1).replace(',', '.'));
            double bytes = v * dataUnitFactor(mData.group(2));
            double out = bytes / dataUnitFactor(mData.group(3));
            return makeResult(String.format(Locale.ROOT, "💾 %s %s = **%s %s**", mData.group(1), mData.group(2).toUpperCase(Locale.ROOT), trimZero(out), mData.group(3).toUpperCase(Locale.ROOT)));
        }

        // 94) Download Time Estimator ("50 GB 100 mbps ne kadar sürede iner")
        if ((low.contains("mbps") || low.contains("indirme suresi")) && (low.contains("gb") || low.contains("mb"))) {
            Matcher mSz = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*(gb|mb)").matcher(low);
            Matcher mSp = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*mbps").matcher(low);
            if (mSz.find() && mSp.find()) {
                double mb = Double.parseDouble(mSz.group(1).replace(',', '.')) * ("gb".equals(mSz.group(2)) ? 1024.0 : 1.0);
                double mbps = Double.parseDouble(mSp.group(1).replace(',', '.'));
                double secs = mbps > 0 ? (mb * 8.0) / mbps : 0;
                int h = (int) (secs / 3600), m = (int) ((secs % 3600) / 60), s = (int) (secs % 60);
                return makeResult(String.format(Locale.ROOT, "⬇️ **%s %s** dosya **%s Mbps** hızla tahmini **%s** sürede iner.",
                        mSz.group(1), mSz.group(2).toUpperCase(Locale.ROOT), mSp.group(1),
                        h > 0 ? (h + " sa " + m + " dk") : (m > 0 ? (m + " dk " + s + " sn") : (s + " saniye"))));
            }
        }

        // 95) Extra Unit Converters (Area / Volume / Speed / Pressure)
        Matcher mU = Pattern.compile("\\b(\\d+(?:[.,]\\d+)?)\\s*(m2|donum|litre|galon|psi|bar|km/s)\\s*(?:kac|nedir)").matcher(low);
        if (mU.find()) {
            double v = Double.parseDouble(mU.group(1).replace(',', '.'));
            String u = mU.group(2);
            if ("m2".equals(u)) return makeResult(String.format(Locale.ROOT, "📐 %.2f m² = **%.3f dönüm**", v, v / 1000.0));
            if ("donum".equals(u)) return makeResult(String.format(Locale.ROOT, "📐 %.2f dönüm = **%,.0f m²**", v, v * 1000.0));
            if ("litre".equals(u)) return makeResult(String.format(Locale.ROOT, "📐 %.2f litre = **%.2f galon**", v, v * 0.264172));
            if ("galon".equals(u)) return makeResult(String.format(Locale.ROOT, "📐 %.2f galon = **%.2f litre**", v, v * 3.78541));
            if ("psi".equals(u)) return makeResult(String.format(Locale.ROOT, "📐 %.1f PSI = **%.2f Bar**", v, v * 0.0689476));
            if ("bar".equals(u)) return makeResult(String.format(Locale.ROOT, "📐 %.2f Bar = **%.1f PSI**", v, v * 14.5038));
            if ("km/s".equals(u)) return makeResult(String.format(Locale.ROOT, "📐 %.1f km/s = **%.2f m/s**", v, v / 3.6));
        }

        // 96) Advanced Offline Math (sqrt, power, factorial, prime, average)
        if (low.contains("karekok")) {
            double n = extractFirstDouble(low);
            if (n >= 0) return makeResult("🧮 √" + trimZero(n) + " = **" + trimZero(Math.sqrt(n)) + "**");
        }
        if (low.contains("ussu")) {
            List<Double> ns = extractAllDoubles(low);
            if (ns.size() >= 2) return makeResult("🧮 " + trimZero(ns.get(0)) + "^" + trimZero(ns.get(1)) + " = **" + trimZero(Math.pow(ns.get(0), ns.get(1))) + "**");
        }
        if (low.contains("faktoriyel")) {
            int n = (int) Math.round(extractFirstDouble(low));
            if (n >= 0 && n <= 20) {
                long f = 1; for (int i = 2; i <= n; i++) f *= i;
                return makeResult("🧮 " + n + "! = **" + String.format(Locale.ROOT, "%,d", f) + "**");
            }
        }
        if (low.contains("asal mi")) {
            long n = Math.round(extractFirstDouble(low));
            if (n >= 2) {
                boolean prime = true;
                for (long i = 2; i * i <= n; i++) if (n % i == 0) { prime = false; break; }
                return makeResult("🧮 **" + n + "** " + (prime ? "**asal sayıdır** ✅" : "asal sayı değildir ❌"));
            }
        }
        if (low.startsWith("ortalama")) {
            List<Double> ns = extractAllDoubles(low);
            if (ns.size() >= 2) {
                double sum = 0; for (double x : ns) sum += x;
                return makeResult(String.format(Locale.ROOT, "🧮 %d sayının ortalaması: **%.2f** (Toplam: %s)", ns.size(), sum / ns.size(), trimZero(sum)));
            }
        }
        return null;
    }

    // ==================== CATEGORY 8 & 9: IDEAS, GAMES, TR GUIDE & QUICK TIMERS (17) ====================
    private static JSONObject handleDailyIdeasGamesAndTurkeyGuide(String msg, String low) throws Exception {
        // 97) Meal / Food Suggestions
        if (low.contains("aksam ne yesem") || low.contains("yemek oner") || low.contains("ne pisirsem")) {
            String[] meals = {"🍗 Fırında Baharatlı Tavuk & Pilav", "🍝 Kremalı Mantarlı Makarna", "🥩 Izgara Köfte & Piyaz", "🍲 Mercimek Çorbası & Fırın Makarna", "🌯 Ev Yapımı Tavuk Tantuni", "🥘 Karnıyarık & Cacık", "🍕 İnce Hamur Ev Pizzası", "🥙 İskender / Yoğurtlu Kebap"};
            return makeResult("🍽️ Bugün için önerim: **" + pick(meals) + "**!\nBeğenmediysen tekrar sor, başka bir seçenek getireyim.");
        }
        if (low.contains("kahvaltida ne yesem") || low.contains("kahvalti oner")) {
            String[] bf = {"🍳 Kaşarlı Menemen & Sıcak Çay", "🥑 Avokadolu Yumurtalı Tost", "🥞 Yulaflı Muzlu Pankek", "🧀 Çıtır Simit, Beyaz Peynir & Zeytin", "🌯 Sucuklu Omlet"};
            return makeResult("☀️ Kahvaltı önerim: **" + pick(bf) + "**!");
        }
        if (low.contains("tatli oner") || low.contains("tatli ne yesem")) {
            String[] ds = {"🍮 Fırın Sütlaç", "🍰 San Sebastian Cheesecake", "🍫 Sıcak Sufle & Dondurma", "🥮 Fıstıklı Künefe", "🍨 Trileçe"};
            return makeResult("🍰 Tatlı önerim: **" + pick(ds) + "**!");
        }

        // 98) Movie / Series Suggestions
        if (low.contains("film oner") || low.contains("film tavsiyesi")) {
            String[] sci = {"Interstellar (Bilim Kurgu)", "Inception (Bilim Kurgu/Gerilim)", "The Matrix (Bilim Kurgu)", "Dune: Part Two (Bilim Kurgu)"};
            String[] com = {"The Truman Show (Komedi/Dram)", "The Grand Budapest Hotel (Komedi)", "G.O.R.A. (Türk Komedi)", "Superbad (Komedi)"};
            String[] all = {"Interstellar", "Inception", "The Dark Knight", "Shutter Island", "The Prestige", "Whiplash", "Parasite", "Fight Club", "The Shawshank Redemption"};
            String p = low.contains("bilim kurgu") ? pick(sci) : (low.contains("komedi") ? pick(com) : pick(all));
            return makeResult("🎬 Film önerim: **" + p + "** — istersen \"izleme listesine " + p.split("\\(")[0].trim() + " ekle\" diyebilirsin!");
        }
        if (low.contains("dizi oner") || low.contains("dizi tavsiyesi")) {
            String[] s = {"Breaking Bad", "Dark", "Severance", "Chernobyl", "Sherlock", "The Bear", "Black Mirror", "Gibi"};
            return makeResult("📺 Dizi önerim: **" + pick(s) + "**!");
        }

        // 99) Book Suggestions
        if (low.contains("kitap oner") || low.contains("kitap tavsiyesi")) {
            String[] b = {"Atomik Alışkanlıklar — James Clear", "1984 — George Orwell", "Sapiens — Yuval Noah Harari", "Simyacı — Paulo Coelho", "Suç ve Ceza — Dostoyevski", "Kürk Mantolu Madonna — Sabahattin Ali", "Dune — Frank Herbert"};
            return makeResult("📚 Kitap önerim: **" + pick(b) + "**!");
        }

        // 100) Bored / Activity Suggestions
        if (low.contains("sikildim") || low.contains("aktivite oner") || low.contains("ne yapsam")) {
            String[] a = {"🎧 Kulaklığını takıp 20 dakikalık tempolu bir yürüyüşe çık!", "📖 15 sayfa kitap oku ve kahve yap.", "🗂️ Telefon galerindeki gereksiz 30 fotoğrafı temizle.", "✍️ M11'de yarının 3 ana hedefini planla.", "🧩 Yeni bir 15 dakikalık eğitici video / belgesel izle."};
            return makeResult("✨ Önerim: " + pick(a));
        }

        // 101-102) Motivation & Productivity Tip
        if (low.contains("motivasyon") || low.contains("motive et") || low.contains("gunun sozu")) {
            String[] q = {
                    "\"Küçük ama her gün atılan adımlar, büyük ama ertelenen planları her zaman yener.\"",
                    "\"Başlamak için mükemmel olmak zorunda değilsin; mükemmel olmak için başlamak zorundasın.\"",
                    "\"Disiplin, o an istediğin şey ile en çok istediğin şey arasında seçim yapmaktır.\"",
                    "\"Bugün yaptığın küçük bir ilerleme, bir ay sonraki halinin sana teşekkürüdür.\"",
                    "\"Zor olan başlamaktır; ilk 5 dakikayı geçince ivme seni taşır.\""
            };
            return makeResult("🔥 " + pick(q));
        }
        if (low.contains("odaklanma tavsiyesi") || low.contains("verimlilik ipucu")) {
            String[] t = {
                    "🎯 **2 Dakika Kuralı:** 2 dakikadan kısa sürecek bir işi erteleme, hemen şimdi bitir!",
                    "🍅 **25/5 Pomodoro:** Tek bir göreve 25 dakika kesintisiz odaklan, sonra 5 dk ekranı bırak.",
                    "📌 **3 Ana Hedef:** Her sabah günün en kritik 3 işini seç; önce en zorunu hallet.",
                    "🔕 **Tek Sekme Kuralı:** Çalışırken telefonu sessize alıp tek bir işe odaklanmak hızı 2 katına çıkarır."
            };
            return makeResult(pick(t));
        }

        // 103) Jokes & Riddles
        if (low.contains("espri yap") || low.contains("fikra anlat")) {
            String[] j = {
                    "😄 Yazılımcı markete gider. Eşi der ki: 'Bir ekmek al, yumurta varsa 10 tane al.' Yazılımcı eve 10 ekmekle döner: 'Yumurta vardı!'",
                    "😄 — Geçen gün taksi çevirdim.\n— Eee?\n— Hâlâ dönüyor!",
                    "😄 — Saat kaç?\n— Bilmem, kolumda değil.\n— M11'e sorsana, o her şeyi biliyor!"
            };
            return makeResult(pick(j));
        }
        if (low.contains("bilmece sor")) {
            String[] r = {
                    "🧩 Bilmece: Çarşıdan aldım bir tane, eve geldim bin tane? → **Nar!**",
                    "🧩 Bilmece: Ağzı var dili yok, nefesi var canı yok, derisi var kanı yok? → **Körük / Balon!**",
                    "🧩 Bilmece: Ben giderim o gider, üstümde gölge eder? → **Şemsiye!**"
            };
            return makeResult(pick(r));
        }

        // 104) Rock Paper Scissors
        if (low.contains("tas kagit makas") || low.equals("tas") || low.equals("kagit") || low.equals("makas")
                || low.contains("tas sectim") || low.contains("kagit sectim") || low.contains("makas sectim")) {
            String[] opts = {"🪨 Taş", "📄 Kağıt", "✂️ Makas"};
            String ai = pick(opts);
            return makeResult("✊ Taş–Kağıt–Makas! Benim seçimim: **" + ai + "**!");
        }

        // 105) English Word of the Day
        if (low.contains("ingilizce kelime") || low.contains("gunun ingilizce")) {
            String[] w = {
                    "🇬🇧 **Resilient** (Dayanıklı, çabuk toparlanan) — *She is remarkably resilient under pressure.*",
                    "🇬🇧 **Momentum** (İvme, hız) — *Keep the momentum going every day.*",
                    "🇬🇧 **Clarity** (Netlik, berraklık) — *Writing down your plan brings instant clarity.*",
                    "🇬🇧 **Breakthrough** (Büyük atılım, çığır açan gelişme) — *A major breakthrough in AI.*",
                    "🇬🇧 **Consistent** (Tutarlı, istikrarlı) — *Consistent effort beats talent.*"
            };
            return makeResult(pick(w));
        }

        // 106) Fun Fact
        if (low.contains("ilginc bilgi") || low.contains("biliyor muydun")) {
            String[] f = {
                    "🧠 Biliyor muydun? Ahtapotların 3 kalbi, 9 beyni ve mavi kanı vardır!",
                    "🌍 Biliyor muydun? Venüs'te bir gün, bir yıldan daha uzundur!",
                    "🍯 Biliyor muydun? Doğal bal asla bozulmaz — 3000 yıllık antik Mısır mezarlarında hâlâ yenilebilir bal bulunmuştur!",
                    "⚡ Biliyor muydun? İnsan beyni uyanıkken yaklaşık 20 watt'lık küçük bir ampulü yakacak kadar elektrik üretir."
            };
            return makeResult(pick(f));
        }

        // 107) All 81 Turkey License Plate Codes (both directions!)
        if (low.contains("plaka") && !low.contains("plakam")) {
            Matcher mNum = Pattern.compile("\\b(0?[1-9]|[1-7]\\d|8[01])\\b").matcher(low);
            if (mNum.find()) {
                int code = Integer.parseInt(mNum.group(1));
                if (code >= 1 && code <= 81) {
                    return makeResult(String.format(Locale.ROOT, "🚗 **%02d** plaka kodu: **%s**", code, TR_PLATES[code]));
                }
            }
            for (int i = 1; i <= 81; i++) {
                if (low.contains(foldTr(TR_PLATES[i]))) {
                    return makeResult(String.format(Locale.ROOT, "🚗 **%s** ilinin plaka kodu: **%02d**", TR_PLATES[i], i));
                }
            }
        }

        // 108) Country Phone Codes & Capitals
        if (low.contains("telefon kodu") || low.contains("alan kodu") || low.contains("baskenti") || low.contains("nerenin kodu")) {
            Matcher mCode = Pattern.compile("\\+(\\d{1,3})").matcher(msg);
            if (mCode.find()) {
                String want = "+" + mCode.group(1);
                for (String[] ci : COUNTRY_INFO) {
                    if (ci[3].startsWith(want)) return makeResult("🌍 **" + ci[3] + "** → **" + ci[1] + "** (Başkent: " + ci[2] + ")");
                }
            }
            for (String[] ci : COUNTRY_INFO) {
                if (low.contains(ci[0])) {
                    return makeResult("🌍 **" + ci[1] + "**\n• Başkent: **" + ci[2] + "**\n• Telefon Kodu: **" + ci[3] + "**");
                }
            }
        }

        // 109-110) Turkey Emergency Numbers & First Aid Quick Reference
        if (low.contains("acil numaralar") || low.contains("ambulans numarasi") || low.contains("dogalgaz ariza") || low.contains("elektrik ariza")) {
            return makeResult("🆘 Türkiye Acil & Önemli Numaralar:\n"
                    + "• **112** — Tek Acil Çağrı (Ambulans, Polis, Jandarma, İtfaiye, AFAD)\n"
                    + "• **182** — MHRS Hastane Randevu\n"
                    + "• **183** — Aile, Kadın, Çocuk Sosyal Destek\n"
                    + "• **186** — Elektrik Arıza · **185** — Su Arıza · **187** — Doğalgaz Acil\n"
                    + "• **114** — Ulusal Zehir Danışma · **177** — Orman Yangını");
        }
        if (low.contains("ilk yardim")) {
            if (low.contains("yanik")) return makeResult("🩹 **Yanık İlk Yardım:** Yanık bölgeyi en az 15–20 dk soğuk (buzsuz!) akan su altında tut; diş macunu/yoğurt sürme, su kabarcıklarını patlatma. Büyük yanıklarda **112**'yi ara.");
            if (low.contains("bogulma")) return makeResult("🩹 **Solunum Tıkanıklığı:** Kişi nefes alamıyorsa hemen **112**'yi arat, öne eğip kürek kemikleri arasına 5 sert vuruş yap; çıkmazsa **Heimlich** (karına içe-yukarı 5 bası) uygula.");
            return makeResult("🩹 **Acil İlk Yardım Temeli:** Güvenliği sağla, bilinci kontrol et, hemen **112**'yi ara, kişiyi gereksiz yere hareket ettirme.");
        }

        // 111-113) Deep Work / Power Nap / Kitchen & Laundry Quick Timers!
        if (low.contains("derin calisma") || low.contains("ders seansi")) {
            int mins = (int) Math.round(extractFirstDouble(low));
            if (mins < 10 || mins > 180) mins = 50;
            Calendar c = Calendar.getInstance(); c.add(Calendar.MINUTE, mins);
            JSONArray ps = new JSONArray().put(makeQuickAutoDelPlan("🎯 Derin Çalışma (" + mins + " dk)", "Odak seansı bitti — 10 dk mola ver!", c));
            return makeResult("🎯 **" + mins + " dk Derin Çalışma Seansı** başlatıldı! Saat **" + fmtHm(c) + "**'de alarm çalacak.", ps, null);
        }
        if (low.contains("sekerleme") || low.contains("power nap") || low.contains("uyku alarmi")) {
            int mins = (int) Math.round(extractFirstDouble(low));
            if (mins < 5 || mins > 90) mins = 20;
            Calendar c = Calendar.getInstance(); c.add(Calendar.MINUTE, mins);
            JSONArray ps = new JSONArray().put(makeQuickAutoDelPlan("😴 Şekerleme / Power Nap (" + mins + " dk)", "Dinç uyanma vakti!", c));
            return makeResult("😴 **" + mins + " dk Power Nap** kuruldu! Saat **" + fmtHm(c) + "**'de telefon + saatte çalacak.", ps, null);
        }
        if (low.contains("cay alarmi") || low.contains("makarna alarmi") || low.contains("firin alarmi") || low.contains("camasir alarmi")) {
            int defM = low.contains("cay") ? 5 : (low.contains("makarna") ? 10 : (low.contains("firin") ? 30 : 60));
            int mins = (int) Math.round(extractFirstDouble(low));
            if (mins <= 0 || mins > 360) mins = defM;
            String lbl = low.contains("cay") ? "☕ Çay Demlendi" : (low.contains("makarna") ? "🍝 Makarna Hazır" : (low.contains("firin") ? "🔥 Fırını Kontrol Et" : "🧺 Çamaşır Makinesi Bitti"));
            Calendar c = Calendar.getInstance(); c.add(Calendar.MINUTE, mins);
            JSONArray ps = new JSONArray().put(makeQuickAutoDelPlan(lbl + " (" + mins + " dk)", "M11 Hızlı Ev Alarmı", c));
            return makeResult(lbl + " alarmı kuruldu (**" + mins + " dk** → **" + fmtHm(c) + "**)!", ps, null);
        }

        return null;
    }

    // ==================== INTERNAL STORAGE & UTILITY HELPERS ====================
    private static SharedPreferences getPref(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static JSONArray getArr(Context ctx, String key) {
        try { return new JSONArray(getPref(ctx).getString(key, "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private static void saveArr(Context ctx, String key, JSONArray arr) {
        getPref(ctx).edit().putString(key, arr.toString()).apply();
    }

    private static JSONArray trimArr(JSONArray arr, int max) {
        if (arr.length() <= max) return arr;
        JSONArray out = new JSONArray();
        for (int i = arr.length() - max; i < arr.length(); i++) out.put(arr.opt(i));
        return out;
    }

    private static int getWaterTodayMl(Context ctx) {
        String today = fmtDate(Calendar.getInstance());
        SharedPreferences sp = getPref(ctx);
        if (!today.equals(sp.getString("water_date", ""))) return 0;
        return sp.getInt("water_ml", 0);
    }

    private static void setWaterTodayMl(Context ctx, int ml) {
        getPref(ctx).edit().putString("water_date", fmtDate(Calendar.getInstance())).putInt("water_ml", Math.max(0, ml)).apply();
    }

    private static double[] computeMonthFinance(Context ctx) {
        String ym = fmtDate(Calendar.getInstance()).substring(0, 7);
        JSONArray arr = getArr(ctx, "finance_log");
        double exp = 0, inc = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && o.optString("date", "").startsWith(ym)) {
                if ("income".equals(o.optString("type"))) inc += o.optDouble("amount", 0);
                else exp += o.optDouble("amount", 0);
            }
        }
        return new double[]{exp, inc};
    }

    private static double[] computeTodayExpense(Context ctx) {
        String today = fmtDate(Calendar.getInstance());
        JSONArray arr = getArr(ctx, "finance_log");
        double exp = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && today.equals(o.optString("date")) && !"income".equals(o.optString("type"))) {
                exp += o.optDouble("amount", 0);
            }
        }
        return new double[]{exp};
    }

    private static String formatSimpleList(Context ctx, String key, String header, String emptyHint) {
        JSONArray arr = getArr(ctx, key);
        if (arr.length() == 0) return header + " şu an boş.\n" + emptyHint;
        StringBuilder sb = new StringBuilder(header).append(" (").append(arr.length()).append("):\n\n");
        for (int i = 0; i < arr.length(); i++) sb.append("• ").append(arr.optString(i)).append("\n");
        return sb.toString().trim();
    }

    private static String removeFromSimpleList(Context ctx, String key, String needleFolded, String okPrefix) {
        JSONArray arr = getArr(ctx, key);
        JSONArray next = new JSONArray();
        List<String> removed = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            String it = arr.optString(i);
            if (!needleFolded.isEmpty() && foldTr(it).contains(needleFolded)) removed.add(it);
            else next.put(it);
        }
        saveArr(ctx, key, next);
        return removed.isEmpty() ? "ℹ️ Listede eşleşen ürün bulunamadı." : (okPrefix + String.join(", ", removed));
    }

    private static JSONObject makePlan(String title, String note, String dateIso, String hm, String repeat, String cat) throws Exception {
        JSONObject p = new JSONObject();
        p.put("title", title); p.put("note", note); p.put("date", dateIso);
        p.put("times", new JSONArray().put(hm)); p.put("repeat", repeat);
        p.put("cat", cat); p.put("sendToWatch", true);
        return p;
    }

    private static JSONObject makeQuickAutoDelPlan(String title, String note, Calendar c) throws Exception {
        JSONObject p = makePlan(title, note, fmtDate(c), fmtHm(c), "once", "urgent");
        p.put("tone", "urgent"); p.put("autoDelete", true); p.put("autoDeleteAfterMin", 0);
        return p;
    }

    private static Calendar parseSimpleTrDate(String raw, boolean futureRollover) {
        if (raw == null) return null;
        String low = foldTr(raw);
        Matcher m = Pattern.compile("\\b(0?[1-9]|[12]\\d|3[01])\\s*(ocak|subat|mart|nisan|mayis|haziran|temmuz|agustos|eylul|ekim|kasim|aralik)[a-z'’]*(?:\\s+(19\\d{2}|20\\d{2}))?").matcher(low);
        if (m.find()) {
            int day = Integer.parseInt(m.group(1));
            int mon = -1;
            for (int i = 0; i < TR_MONTH_KEYS.length; i++) if (TR_MONTH_KEYS[i].equals(m.group(2))) { mon = i; break; }
            if (mon >= 0) {
                Calendar now = Calendar.getInstance();
                Calendar c = (Calendar) now.clone();
                int yr = m.group(3) != null ? Integer.parseInt(m.group(3)) : now.get(Calendar.YEAR);
                c.set(yr, mon, Math.min(day, 28), 12, 0, 0);
                c.set(Calendar.DAY_OF_MONTH, Math.min(day, c.getActualMaximum(Calendar.DAY_OF_MONTH)));
                if (futureRollover && m.group(3) == null && c.before(now)) c.add(Calendar.YEAR, 1);
                return c;
            }
        }
        return null;
    }

    private static long daysBetween(Calendar a, Calendar b) {
        long diff = b.getTimeInMillis() - a.getTimeInMillis();
        return Math.max(0, (long) Math.ceil(diff / 86_400_000.0));
    }

    private static String getTurkishZodiac(int d, int m) {
        if ((m == 3 && d >= 21) || (m == 4 && d <= 20)) return "Koç ♈";
        if ((m == 4 && d >= 21) || (m == 5 && d <= 21)) return "Boğa ♉";
        if ((m == 5 && d >= 22) || (m == 6 && d <= 22)) return "İkizler ♊";
        if ((m == 6 && d >= 23) || (m == 7 && d <= 22)) return "Yengeç ♋";
        if ((m == 7 && d >= 23) || (m == 8 && d <= 22)) return "Aslan ♌";
        if ((m == 8 && d >= 23) || (m == 9 && d <= 22)) return "Başak ♍";
        if ((m == 9 && d >= 23) || (m == 10 && d <= 22)) return "Terazi ♎";
        if ((m == 10 && d >= 23) || (m == 11 && d <= 21)) return "Akrep ♏";
        if ((m == 11 && d >= 22) || (m == 12 && d <= 21)) return "Yay ♐";
        if ((m == 12 && d >= 22) || (m == 1 && d <= 20)) return "Oğlak ♑";
        if ((m == 1 && d >= 21) || (m == 2 && d <= 19)) return "Kova ♒";
        return "Balık ♓";
    }

    private static boolean isValidTckn(String tc) {
        if (tc == null || tc.length() != 11 || tc.charAt(0) == '0') return false;
        int[] d = new int[11];
        for (int i = 0; i < 11; i++) d[i] = tc.charAt(i) - '0';
        int odd = d[0] + d[2] + d[4] + d[6] + d[8];
        int even = d[1] + d[3] + d[5] + d[7];
        int c10 = ((odd * 7) - even) % 10;
        if (c10 < 0) c10 += 10;
        int c11 = (odd + even + d[9]) % 10;
        return d[9] == c10 && d[10] == c11;
    }

    private static double dataUnitFactor(String u) {
        if ("kb".equals(u)) return 1024.0;
        if ("mb".equals(u)) return 1024.0 * 1024.0;
        if ("gb".equals(u)) return 1024.0 * 1024.0 * 1024.0;
        return 1024.0 * 1024.0 * 1024.0 * 1024.0;
    }

    private static String toRoman(int n) {
        int[] vals = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
        String[] syms = {"M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < vals.length; i++) {
            while (n >= vals[i]) { sb.append(syms[i]); n -= vals[i]; }
        }
        return sb.toString();
    }

    private static List<Double> extractAllDoubles(String s) {
        List<Double> out = new ArrayList<>();
        Matcher m = Pattern.compile("\\d+(?:[.,]\\d+)?").matcher(s);
        while (m.find()) {
            try { out.add(Double.parseDouble(m.group().replace(',', '.'))); } catch (Exception ignored) {}
        }
        return out;
    }

    private static double extractFirstDouble(String s) {
        List<Double> l = extractAllDoubles(s);
        return l.isEmpty() ? 0 : l.get(0);
    }

    private static String trimZero(double v) {
        return v == Math.floor(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.2f", v);
    }

    private static String pick(String[] arr) {
        return arr[RNG.nextInt(arr.length)];
    }

    private static String foldTr(String s) {
        if (s == null) return "";
        return s.replace('İ', 'i').replace('I', 'i')
                .toLowerCase(Locale.ROOT).replace("\u0307", "")
                .replace('ç', 'c').replace('ğ', 'g').replace('ı', 'i')
                .replace('ö', 'o').replace('ş', 's').replace('ü', 'u');
    }

    private static String capitalizeTr(String s) {
        if (s == null || s.isEmpty()) return "";
        Locale tr = new Locale("tr", "TR");
        return s.substring(0, 1).toUpperCase(tr) + s.substring(1);
    }

    private static String fmtDate(Calendar c) {
        return String.format(Locale.ROOT, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    private static String fmtHm(Calendar c) {
        return String.format(Locale.ROOT, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }
}
