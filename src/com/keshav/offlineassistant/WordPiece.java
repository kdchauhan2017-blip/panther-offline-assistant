package com.keshav.offlineassistant;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The tokeniser the MiniLM model was trained with: lowercase WordPiece. */
public class WordPiece {

    public static final int MAX_LEN = 64;
    private static final int CLS = 101, SEP = 102, PAD = 0, UNK = 100;

    private final Map<String, Integer> vocab = new HashMap<String, Integer>();

    public WordPiece(InputStream in) throws Exception {
        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        String line;
        int id = 0;
        while ((line = r.readLine()) != null) {
            vocab.put(line.trim(), id++);
        }
        r.close();
    }

    public long[] ids(String text) {
        List<Long> out = new ArrayList<Long>();
        out.add((long) CLS);

        for (String token : basicTokens(text)) {
            for (long id : wordPiece(token)) {
                if (out.size() >= MAX_LEN - 1) break;
                out.add(id);
            }
        }
        out.add((long) SEP);

        long[] ids = new long[MAX_LEN];
        long[] mask = new long[MAX_LEN];
        for (int i = 0; i < MAX_LEN; i++) {
            if (i < out.size()) {
                ids[i] = out.get(i);
                mask[i] = 1L;
            } else {
                ids[i] = PAD;
                mask[i] = 0L;
            }
        }
        return ids;
    }

    public long[] maskFor(long[] ids) {
        long[] mask = new long[MAX_LEN];
        for (int i = 0; i < MAX_LEN; i++) mask[i] = ids[i] == PAD ? 0L : 1L;
        return mask;
    }

    private List<String> basicTokens(String text) {
        String s = Normalizer.normalize(text.toLowerCase(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        List<String> out = new ArrayList<String>();
        for (String t : s.split("[^a-z0-9]+")) {
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    private List<Long> wordPiece(String word) {
        List<Long> out = new ArrayList<Long>();
        if (vocab.containsKey(word)) {
            out.add(vocab.get(word).longValue());
            return out;
        }
        int start = 0;
        while (start < word.length()) {
            int end = word.length();
            Integer found = null;
            while (start < end) {
                String piece = (start > 0 ? "##" : "") + word.substring(start, end);
                if (vocab.containsKey(piece)) {
                    found = vocab.get(piece);
                    break;
                }
                end--;
            }
            if (found == null) {
                out.clear();
                out.add((long) UNK);
                return out;
            }
            out.add(found.longValue());
            start = end;
        }
        return out;
    }
}
