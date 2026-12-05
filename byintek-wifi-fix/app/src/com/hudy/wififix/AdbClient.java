package com.hudy.wififix;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

/** Minimal ADB-over-TCP client (enough for auth + shell/root services). */
public class AdbClient {
    private static final int A_CNXN = 0x4e584e43;
    private static final int A_AUTH = 0x48545541;
    private static final int A_OPEN = 0x4e45504f;
    private static final int A_OKAY = 0x59414b4f;
    private static final int A_CLSE = 0x45534c43;
    private static final int A_WRTE = 0x45545257;
    private static final int VERSION = 0x01000000;
    private static final int MAXDATA = 256 * 1024;

    private static final byte[] SHA1_PREFIX = {
        0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
    };

    public interface Log { void log(String s); }

    private final File keyDir;
    private final Log log;
    private Socket sock;
    private DataInputStream in;
    private OutputStream out;
    private int nextLocalId = 1;

    public AdbClient(File keyDir, Log log) {
        this.keyDir = keyDir;
        this.log = log;
    }

    // ---------- keys ----------
    private KeyPair loadOrCreateKeys() throws Exception {
        File priv = new File(keyDir, "adbkey.pk8");
        File pub = new File(keyDir, "adbkey.x509");
        KeyFactory kf = KeyFactory.getInstance("RSA");
        if (priv.exists() && pub.exists()) {
            PrivateKey pk = kf.generatePrivate(new PKCS8EncodedKeySpec(readAll(priv)));
            RSAPublicKey pu = (RSAPublicKey) kf.generatePublic(new X509EncodedKeySpec(readAll(pub)));
            return new KeyPair(pu, pk);
        }
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair kp = g.generateKeyPair();
        writeAll(priv, kp.getPrivate().getEncoded());
        writeAll(pub, kp.getPublic().getEncoded());
        return kp;
    }

    private static byte[] readAll(File f) throws IOException {
        try (FileInputStream s = new FileInputStream(f)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = s.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        }
    }

    private static void writeAll(File f, byte[] d) throws IOException {
        try (FileOutputStream s = new FileOutputStream(f)) { s.write(d); }
    }

    /** Android "mincrypt" RSAPublicKey struct, base64 + " name\0". */
    private static byte[] androidPubKey(RSAPublicKey key) {
        final int words = 64; // 2048 bits
        BigInteger n = key.getModulus();
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger rr = BigInteger.ONE.shiftLeft(2048).modPow(BigInteger.valueOf(2), n);
        BigInteger n0inv = n.mod(r32).modInverse(r32).negate().mod(r32);
        ByteBuffer bb = ByteBuffer.allocate(4 + 4 + words * 4 + words * 4 + 4).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(words);
        bb.putInt(n0inv.intValue());
        BigInteger t = n;
        for (int i = 0; i < words; i++) { bb.putInt(t.mod(r32).intValue()); t = t.shiftRight(32); }
        t = rr;
        for (int i = 0; i < words; i++) { bb.putInt(t.mod(r32).intValue()); t = t.shiftRight(32); }
        bb.putInt(key.getPublicExponent().intValue());
        String b64 = android.util.Base64.encodeToString(bb.array(), android.util.Base64.NO_WRAP);
        byte[] s = (b64 + " wififix@projector").getBytes();
        byte[] res = new byte[s.length + 1];
        System.arraycopy(s, 0, res, 0, s.length);
        return res;
    }

    // ---------- wire ----------
    private void send(int cmd, int a0, int a1, byte[] data) throws IOException {
        if (data == null) data = new byte[0];
        int sum = 0;
        for (byte b : data) sum += (b & 0xff);
        ByteBuffer h = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        h.putInt(cmd).putInt(a0).putInt(a1).putInt(data.length).putInt(sum).putInt(~cmd);
        out.write(h.array());
        out.write(data);
        out.flush();
    }

    private static class Msg { int cmd, a0, a1; byte[] data; }

    private Msg recv() throws IOException {
        byte[] hb = new byte[24];
        in.readFully(hb);
        ByteBuffer h = ByteBuffer.wrap(hb).order(ByteOrder.LITTLE_ENDIAN);
        Msg m = new Msg();
        m.cmd = h.getInt(); m.a0 = h.getInt(); m.a1 = h.getInt();
        int len = h.getInt();
        m.data = new byte[len];
        in.readFully(m.data);
        return m;
    }

    private static byte[] cstr(String s) {
        byte[] b = s.getBytes();
        byte[] r = new byte[b.length + 1];
        System.arraycopy(b, 0, r, 0, b.length);
        return r;
    }

    // ---------- public API ----------
    /** Connects and authenticates. Returns true when connected. */
    public boolean connect(String host, int port, int authWaitMs) throws Exception {
        close();
        KeyPair kp = loadOrCreateKeys();
        sock = new Socket();
        sock.connect(new InetSocketAddress(host, port), 5000);
        sock.setSoTimeout(10000);
        in = new DataInputStream(sock.getInputStream());
        out = sock.getOutputStream();
        send(A_CNXN, VERSION, MAXDATA, cstr("host::"));
        boolean sentSig = false, sentPub = false;
        while (true) {
            Msg m = recv();
            if (m.cmd == A_CNXN) return true;
            if (m.cmd != A_AUTH) continue;
            if (m.a0 == 1 && !sentSig) {
                byte[] toSign = new byte[SHA1_PREFIX.length + m.data.length];
                System.arraycopy(SHA1_PREFIX, 0, toSign, 0, SHA1_PREFIX.length);
                System.arraycopy(m.data, 0, toSign, SHA1_PREFIX.length, m.data.length);
                Signature s = Signature.getInstance("NONEwithRSA");
                s.initSign(kp.getPrivate());
                s.update(toSign);
                send(A_AUTH, 2, 0, s.sign());
                sentSig = true;
            } else if (m.a0 == 1 && !sentPub) {
                log.log("First run: approve 'Allow USB debugging' on screen (tick Always allow).");
                send(A_AUTH, 3, 0, androidPubKey((RSAPublicKey) kp.getPublic()));
                sentPub = true;
                sock.setSoTimeout(authWaitMs);
            } else {
                return false;
            }
        }
    }

    /** Opens a service (e.g. "shell:id" or "root:") and returns all its output. */
    public String run(String service) throws IOException {
        int local = nextLocalId++;
        send(A_OPEN, local, 0, cstr(service));
        StringBuilder sb = new StringBuilder();
        int remote = 0;
        sock.setSoTimeout(20000);
        while (true) {
            Msg m;
            try { m = recv(); } catch (IOException e) { break; } // root: closes the socket
            // Ignore leftovers addressed to an earlier stream (e.g. a late CLSE from the previous command).
            if (m.a1 != local) continue;
            if (m.cmd == A_OKAY) { remote = m.a0; continue; }
            if (m.cmd == A_WRTE) {
                sb.append(new String(m.data));
                send(A_OKAY, local, m.a0, null);
                continue;
            }
            if (m.cmd == A_CLSE) {
                if (remote != 0) send(A_CLSE, local, remote, null);
                break;
            }
        }
        return sb.toString();
    }

    public void close() {
        try { if (sock != null) sock.close(); } catch (Exception ignored) {}
        sock = null;
    }
}
