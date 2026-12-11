package com.kocak.edits;

import de.sciss.jump3r.mp3.BitStream;
import de.sciss.jump3r.mp3.GainAnalysis;
import de.sciss.jump3r.mp3.GetAudio;
import de.sciss.jump3r.mp3.ID3Tag;
import de.sciss.jump3r.mp3.Lame;
import de.sciss.jump3r.mp3.LameGlobalFlags;
import de.sciss.jump3r.mp3.MPEGMode;
import de.sciss.jump3r.mp3.Parse;
import de.sciss.jump3r.mp3.Presets;
import de.sciss.jump3r.mp3.Quantize;
import de.sciss.jump3r.mp3.QuantizePVT;
import de.sciss.jump3r.mp3.Reservoir;
import de.sciss.jump3r.mp3.Takehiro;
import de.sciss.jump3r.mp3.VBRTag;
import de.sciss.jump3r.mp3.Version;
import de.sciss.jump3r.mpg.Common;
import de.sciss.jump3r.mpg.Interface;
import de.sciss.jump3r.mpg.MPGLib;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Saf Java MP3 kodlayıcı (LAME'in Java portu jump3r, LGPL).
 * jump3r'ın kendi LameEncoder sınıfı javax.sound kullandığı için (Android'de yok)
 * modüller burada aynı sırayla elle bağlanır.
 */
public final class Mp3 implements Closeable {
    private final Lame lame = new Lame();
    private final LameGlobalFlags gfp;
    private final OutputStream out;
    private final byte[] buf;
    private int[] li = new int[0], ri = new int[0];

    public Mp3(File file, int sampleRate, int channels, int kbps) throws IOException {
        GainAnalysis ga = new GainAnalysis();
        BitStream bs = new BitStream();
        Presets p = new Presets();
        QuantizePVT qupvt = new QuantizePVT();
        Quantize qu = new Quantize();
        VBRTag vbr = new VBRTag();
        Version ver = new Version();
        ID3Tag id3 = new ID3Tag();
        Reservoir rv = new Reservoir();
        Takehiro tak = new Takehiro();
        Parse parse = new Parse();
        MPGLib mpg = new MPGLib();
        Interface intf = new Interface();
        Common common = new Common();
        GetAudio gaud = new GetAudio();

        lame.setModules(ga, bs, p, qupvt, qu, vbr, ver, id3, mpg);
        bs.setModules(ga, mpg, ver, vbr);
        id3.setModules(bs, ver);
        p.setModules(lame);
        qu.setModules(bs, rv, qupvt, tak);
        qupvt.setModules(tak, rv, lame.enc.psy);
        rv.setModules(bs);
        tak.setModules(qupvt);
        vbr.setModules(lame, bs, ver);
        gaud.setModules(parse, mpg);
        parse.setModules(ver, id3, p);
        mpg.setModules(intf, common);
        intf.setModules(vbr, common);

        gfp = lame.lame_init();
        gfp.num_channels = channels;
        gfp.in_samplerate = sampleRate;
        gfp.out_samplerate = sampleRate;
        gfp.mode = channels == 1 ? MPEGMode.MONO : MPEGMode.JOINT_STEREO;
        gfp.brate = kbps;
        gfp.quality = 2; // yüksek kalite (0 en yavaş/en iyi, 9 en hızlı)
        id3.id3tag_init(gfp);
        gfp.write_id3tag_automatic = false;
        gfp.findReplayGain = false;
        if (lame.lame_init_params(gfp) < 0) throw new IOException("MP3 kodlayıcı başlatılamadı");
        buf = new byte[1024 * 1024];
        out = new BufferedOutputStream(new FileOutputStream(file), 1 << 16);
    }

    /** -1..1 aralığında float örnekler (mono'da r yok sayılır). */
    public void write(float[] l, float[] r, int n) throws IOException {
        if (li.length < n) { li = new int[n]; ri = new int[n]; }
        for (int i = 0; i < n; i++) {
            li[i] = toInt(l[i]);
            ri[i] = toInt(r == null ? l[i] : r[i]);
        }
        int off = 0;
        while (off < n) {
            int m = Math.min(n - off, 8192);
            int[] a = li, b = ri;
            if (off > 0) {
                a = java.util.Arrays.copyOfRange(li, off, off + m);
                b = java.util.Arrays.copyOfRange(ri, off, off + m);
            }
            int k = lame.lame_encode_buffer_int(gfp, a, b, m, buf, 0, buf.length);
            if (k < 0) throw new IOException("MP3 kodlama hatası " + k);
            out.write(buf, 0, k);
            off += m;
        }
    }

    private static int toInt(float v) {
        if (v > 1f) v = 1f; else if (v < -1f) v = -1f;
        return (int) (v * 2147483000.0);
    }

    @Override
    public void close() throws IOException {
        try {
            int k = lame.lame_encode_flush(gfp, buf, 0, buf.length);
            if (k > 0) out.write(buf, 0, k);
        } finally {
            lame.lame_close(gfp);
            out.close();
        }
    }
}
