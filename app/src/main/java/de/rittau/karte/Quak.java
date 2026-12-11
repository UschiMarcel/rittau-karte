package de.rittau.karte;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

/**
 * Das Quaken der Ente – derselbe Klang wie auf der Website (Portfolio, Enten unten am Rand):
 * Sägezahn mit fallender Tonhöhe, zwei Formant-Filter, etwas Rauheit.
 * Wie beim Antippen der Ente auf der Website: erst Mama („Quak!“), kurz danach das Küken („quak“).
 * Der Klang wird einmal berechnet und dann nur noch abgespielt.
 */
final class Quak {

    private static final int RATE = 44100;
    private static short[] pcm;

    private Quak() {
    }

    /** Spielt Mama + Küken. Darf vom Haupt-Thread aufgerufen werden. */
    static void play() {
        new Thread(() -> {
            try {
                short[] data = samples();
                AudioTrack track = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build())
                        .setAudioFormat(new AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(RATE)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build())
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .setBufferSizeInBytes(data.length * 2)
                        .build();
                track.write(data, 0, data.length);
                track.play();
                Thread.sleep(data.length * 1000L / RATE + 150);
                track.stop();
                track.release();
            } catch (Exception ignored) {
                // Kein Ton ist kein Drama – die Karte ist trotzdem angekommen.
            }
        }, "quak").start();
    }

    static synchronized short[] samples() {
        if (pcm == null) {
            float[] mix = new float[(int) (RATE * 0.55)];
            ton(mix, false, 0);
            ton(mix, true, 0.26);
            // Auf der Website ist der Ton recht leise; am Handy-Lautsprecher auf gut hörbar normalisieren.
            float peak = 0.0001f;
            for (float v : mix) peak = Math.max(peak, Math.abs(v));
            float gain = 0.85f / peak;
            pcm = new short[mix.length];
            for (int i = 0; i < mix.length; i++) {
                float v = Math.max(-1f, Math.min(1f, mix[i] * gain));
                pcm[i] = (short) (v * 32000);
            }
        }
        return pcm;
    }

    /** Exponentielle Rampe wie exponentialRampToValueAtTime im Web-Audio. */
    private static double ramp(double from, double to, double t, double t0, double t1) {
        if (t <= t0) return from;
        if (t >= t1) return to;
        return from * Math.pow(to / from, (t - t0) / (t1 - t0));
    }

    /** Ein Quaken; klein = Küken. Gleiche Werte wie ton() auf der Website. */
    private static void ton(float[] out, boolean klein, double wann) {
        double d = klein ? 0.12 : 0.22, f0 = klein ? 560 : 260;
        double peak = klein ? 0.22 : 0.3, lfoF = klein ? 70 : 48;
        double[][] formants = {
                {klein ? 1700 : 1050, 5, 1},
                {klein ? 3000 : 2300, 7, 0.55}
        };
        double[][] z = new double[formants.length][4]; // x1, x2, y1, y2 je Filter

        int start = (int) (wann * RATE);
        int len = (int) ((d + 0.03) * RATE);
        double phase = 0;
        for (int n = 0; n < len && start + n < out.length; n++) {
            double t = n / (double) RATE;

            // Tonhöhe: f0·1,3 → f0 (35 ms) → f0·0,7 (bis d)
            double f = t < 0.035 ? ramp(f0 * 1.3, f0, t, 0, 0.035) : ramp(f0, f0 * 0.7, t, 0.035, d);
            phase += f / RATE;
            phase -= Math.floor(phase);
            double saw = 2 * phase - 1;
            double dt = f / RATE; // polyBLEP gegen Aliasing, das Web-Audio macht das von selbst
            if (phase < dt) {
                double x = phase / dt;
                saw -= x + x - x * x - 1;
            } else if (phase > 1 - dt) {
                double x = (phase - 1) / dt;
                saw -= x * x + x + x + 1;
            }

            double sum = 0;
            for (int k = 0; k < formants.length; k++) {
                double fc = ramp(formants[k][0] * 1.15, formants[k][0] * 0.8, t, 0, d);
                double q = formants[k][1];
                double w0 = 2 * Math.PI * fc / RATE;
                double alpha = Math.sin(w0) / (2 * q);
                double a0 = 1 + alpha;
                double b0 = alpha / a0, b2 = -alpha / a0;
                double a1 = -2 * Math.cos(w0) / a0, a2 = (1 - alpha) / a0;
                double[] s = z[k];
                double y = b0 * saw + b2 * s[1] - a1 * s[2] - a2 * s[3];
                s[1] = s[0];
                s[0] = saw;
                s[3] = s[2];
                s[2] = y;
                sum += y * formants[k][2] * 2.2;
            }

            double rau = 0.7 + 0.3 * Math.sin(2 * Math.PI * lfoF * t);
            double env = t < 0.012 ? ramp(0.0001, peak, t, 0, 0.012) : ramp(peak, 0.0001, t, 0.012, d);
            if (t > d) env = 0.0001;
            out[start + n] += (float) (sum * rau * env);
        }
    }
}
