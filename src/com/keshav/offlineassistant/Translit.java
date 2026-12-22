package com.keshav.offlineassistant;

import java.util.HashMap;
import java.util.Map;

/**
 * Devanagari to Latin letters, so Hindi text can be compared against the
 * romanised Hindi examples the matcher already carries. Rough by design: the
 * embedding model only needs the sounds to line up.
 */
public class Translit {

    private static final Map<Character, String> MAP = new HashMap<Character, String>();

    static {
        String[] table = {
                "अ", "a", "आ", "aa", "इ", "i", "ई", "ee", "उ", "u", "ऊ", "oo", "ऋ", "ri",
                "ए", "e", "ऐ", "ai", "ओ", "o", "औ", "au",
                "ा", "aa", "ि", "i", "ी", "ee", "ु", "u", "ू", "oo", "ृ", "ri",
                "े", "e", "ै", "ai", "ो", "o", "ौ", "au",
                "ं", "n", "ँ", "n", "ः", "h", "्", "",
                "क", "k", "ख", "kh", "ग", "g", "घ", "gh", "ङ", "ng",
                "च", "ch", "छ", "chh", "ज", "j", "झ", "jh", "ञ", "n",
                "ट", "t", "ठ", "th", "ड", "d", "ढ", "dh", "ण", "n",
                "त", "t", "थ", "th", "द", "d", "ध", "dh", "न", "n",
                "प", "p", "फ", "ph", "ब", "b", "भ", "bh", "म", "m",
                "य", "y", "र", "r", "ल", "l", "व", "v",
                "श", "sh", "ष", "sh", "स", "s", "ह", "h", "ळ", "l",
                "क़", "q", "ख़", "kh", "ग़", "g", "ज़", "z", "ड़", "r",
                "ढ़", "rh", "फ़", "f", "य़", "y",
                "०", "0", "१", "1", "२", "2", "३", "3", "४", "4",
                "५", "5", "६", "6", "७", "7", "८", "8", "९", "9",
                "।", " ", "॥", " "
        };
        for (int i = 0; i + 1 < table.length; i += 2) {
            MAP.put(table[i].charAt(0), table[i + 1]);
        }
    }

    public static String toLatin(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            String rep = MAP.get(c);
            sb.append(rep == null ? String.valueOf(c) : rep);
        }
        return sb.toString();
    }

    public static boolean hasDevanagari(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x0900 && c <= 0x097F) return true;
        }
        return false;
    }
}
