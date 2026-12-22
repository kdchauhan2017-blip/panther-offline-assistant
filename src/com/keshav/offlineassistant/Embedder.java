package com.keshav.offlineassistant;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.util.HashMap;
import java.util.Map;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

/** Turns a sentence into a 384-number vector using a small on-device model. */
public class Embedder {

    private static final String MODEL = "model/embed.onnx";
    private static final String VOCAB = "model/vocab.txt";

    private OrtEnvironment env;
    private OrtSession session;
    private WordPiece tokenizer;

    public synchronized boolean load(Context ctx) {
        if (session != null) return true;
        try {
            tokenizer = new WordPiece(ctx.getAssets().open(VOCAB));
            byte[] model = readAll(ctx.getAssets().open(MODEL));
            env = OrtEnvironment.getEnvironment();
            OrtSession.SessionOptions opts = new OrtSession.SessionOptions();
            opts.setIntraOpNumThreads(1);
            session = env.createSession(model, opts);
            return true;
        } catch (Throwable t) {
            session = null;
            return false;
        }
    }

    public boolean ready() {
        return session != null;
    }

    /** Null when the model is not loaded. */
    public float[] embed(String text) {
        if (session == null || tokenizer == null) return null;
        try {
            long[] ids = tokenizer.ids(text);
            long[] mask = tokenizer.maskFor(ids);
            long[] types = new long[WordPiece.MAX_LEN];

            Map<String, OnnxTensor> in = new HashMap<String, OnnxTensor>();
            in.put("input_ids", OnnxTensor.createTensor(env,
                    LongBuffer.wrap(ids), new long[]{1, WordPiece.MAX_LEN}));
            in.put("attention_mask", OnnxTensor.createTensor(env,
                    LongBuffer.wrap(mask), new long[]{1, WordPiece.MAX_LEN}));
            in.put("token_type_ids", OnnxTensor.createTensor(env,
                    LongBuffer.wrap(types), new long[]{1, WordPiece.MAX_LEN}));

            OrtSession.Result res = session.run(in);
            float[][][] hidden = (float[][][]) res.get(0).getValue();

            int dim = hidden[0][0].length;
            float[] vec = new float[dim];
            int counted = 0;
            for (int i = 0; i < WordPiece.MAX_LEN; i++) {
                if (mask[i] == 0) continue;
                counted++;
                for (int j = 0; j < dim; j++) vec[j] += hidden[0][i][j];
            }
            if (counted == 0) counted = 1;

            double norm = 0;
            for (int j = 0; j < dim; j++) {
                vec[j] /= counted;
                norm += vec[j] * (double) vec[j];
            }
            norm = Math.sqrt(norm);
            if (norm > 0) for (int j = 0; j < dim; j++) vec[j] /= norm;

            for (OnnxTensor t : in.values()) {
                try {
                    t.close();
                } catch (Throwable ignored) {
                }
            }
            res.close();
            return vec;
        } catch (Throwable t) {
            return null;
        }
    }

    public static double cosine(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) return -1;
        double d = 0;
        for (int i = 0; i < a.length; i++) d += a[i] * (double) b[i];
        return d;
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toByteArray();
    }
}
