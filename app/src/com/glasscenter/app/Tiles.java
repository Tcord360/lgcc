package com.glasscenter.app;

import android.content.Context;
import android.content.res.Resources;
import java.util.*;

/** The names of Samsung's quick panel buttons, in English, Dutch and whatever language the phone uses. Never opens the panel. */
final class Tiles {
    private static final String SYSUI = "com.android.systemui";
    private static final Map<Integer, String[]> NAMES = new HashMap<>();
    private static final Map<Integer, String[]> KEYS = new HashMap<>();
    static {
        NAMES.put(Sys.AIRPLANE, new String[]{"Airplane mode", "Aeroplane mode", "Flight mode", "Vliegtuigstand", "Vliegtuigmodus"});
        NAMES.put(Sys.DATA, new String[]{"Mobile data", "Mobiele data", "Mobiele gegevens"});
        NAMES.put(Sys.HOTSPOT, new String[]{"Mobile Hotspot", "Hotspot", "Mobiele hotspot"});
        NAMES.put(Sys.DARK, new String[]{"Dark mode", "Dark theme", "Donkere modus", "Donker thema"});
        NAMES.put(Sys.SAVER, new String[]{"Power saving", "Power saving mode", "Battery saver", "Energiebesparing"});
        NAMES.put(Sys.LOCATION, new String[]{"Location", "Locatie"});
        NAMES.put(Sys.NFC, new String[]{"NFC", "NFC and contactless payments", "NFC en contactloze betalingen"});
        NAMES.put(Sys.EYE, new String[]{"Eye comfort shield", "Night Light", "Blue light filter", "Oogcomfortfilter", "Oogcomfort"});
        NAMES.put(Sys.AOD, new String[]{"Always On Display"});
        NAMES.put(Sys.RECORD, new String[]{"Screen recorder", "Screen record", "Screen recording", "Record screen", "Schermrecorder", "Schermopname", "Schermopnemer", "Scherm opnemen"});
        NAMES.put(Sys.SHARE, new String[]{"Quick Share"});
        NAMES.put(Sys.DIM, new String[]{"Extra dim", "Extra dimmen", "Extra gedimd"});
        NAMES.put(Sys.DOLBY, new String[]{"Dolby Atmos"});
        NAMES.put(Sys.MODES, new String[]{"Modes and Routines", "Modes", "Modi en routines", "Modi"});
        // names of Samsung's and Android's own texts, so other phone languages work too
        KEYS.put(Sys.AIRPLANE, new String[]{"airplane_mode", "quick_settings_airplane_mode_label", "quick_settings_flight_mode_label"});
        KEYS.put(Sys.DATA, new String[]{"mobile_data", "quick_settings_mobile_data_label", "quick_settings_cellular_detail_title"});
        KEYS.put(Sys.HOTSPOT, new String[]{"quick_settings_hotspot_label", "quick_settings_mobile_hotspot_label"});
        KEYS.put(Sys.DARK, new String[]{"quick_settings_ui_mode_night_label", "quick_settings_dark_mode_label"});
        KEYS.put(Sys.SAVER, new String[]{"battery_detail_switch_title", "quick_settings_power_saving_label"});
        KEYS.put(Sys.LOCATION, new String[]{"quick_settings_location_label"});
        KEYS.put(Sys.NFC, new String[]{"quick_settings_nfc_label"});
        KEYS.put(Sys.EYE, new String[]{"quick_settings_night_display_label", "quick_settings_bluelightfilter_label"});
        KEYS.put(Sys.RECORD, new String[]{"quick_settings_screen_record_label", "screenrecord_name"});
        KEYS.put(Sys.DIM, new String[]{"reduce_bright_colors_feature_name", "quick_settings_reduce_bright_colors_label"});
    }
    static boolean knows(int id) { return NAMES.containsKey(id); }

    static String name(int id) { return NAMES.get(id)[0]; }

    static List<String> labels(Context c, int id) {
        List<String> out = new ArrayList<>();
        try {
            Resources r = c.createPackageContext(SYSUI, 0).getResources();
            for (String k : KEYS.getOrDefault(id, new String[0])) {
                int n = r.getIdentifier(k, "string", SYSUI);
                if (n != 0) out.add(clean(r.getString(n)));
            }
        } catch (Exception ignored) { }
        for (String n : NAMES.get(id)) out.add(clean(n));
        return out;
    }
    static String clean(CharSequence t) {
        return t == null ? "" : t.toString().toLowerCase(Locale.ROOT).replaceAll("[\\s\\u00a0\\u00ad-]+", " ").trim();
    }
    /** "airplane mode, off, button" matches "airplane mode"; "location sharing" does not match "location". */
    private static final String[] STATES = {"on", "off", "aan", "uit", "button", "knop", "switch", "start", "stop"};
    static boolean matches(String text, List<String> labels) {
        for (String l : labels) if (!l.isEmpty() && text.startsWith(l)) {
            String rest = text.substring(l.length());
            if (rest.isEmpty() || ",.;:".indexOf(rest.charAt(0)) >= 0) return true;
            // some versions put the state on a second line instead of after a comma
            for (String w : STATES) if (rest.equals(" " + w) || rest.startsWith(" " + w + " ") || rest.startsWith(" " + w + ",")) return true;
        }
        return false;
    }
}
