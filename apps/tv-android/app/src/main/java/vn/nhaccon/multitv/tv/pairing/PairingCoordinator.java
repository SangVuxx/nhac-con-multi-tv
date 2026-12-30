package vn.nhaccon.multitv.tv.pairing;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;

/**
 * LAN QR pairing state machine (no socket, transport or UI).
 * The caller starts/approves sessions only from a locally authenticated TV parent UI.
 * Network clients may only submit proof over an already pinned TLS connection.
 * Pairing does not itself authenticate subsequent control commands.
 */
public final class PairingCoordinator {
    public static final long INVITE_TTL_MS = 120_000L;
    private static final int MAX_FAILURES = 5;
    private static final String DOMAIN = "nhac-con-multi-tv:lan-pair:v1";
    private final SecureRandom random;
    private final String deviceId;
    private Active active;

    public interface Registry {
        /** Atomically persist a public key scoped to this TV. Throw if not committed. */
        void register(String controllerId, String label, byte[] publicKeyDer);
    }

    public static final class Invitation {
        public final String deviceId, sessionId, tlsCertificateSha256, tokenHex;
        public final long expiresAtElapsedMs;
        Invitation(String deviceId,String sessionId,String pin,String token,long expires) {
            this.deviceId=deviceId; this.sessionId=sessionId;
            this.tlsCertificateSha256=pin; this.tokenHex=token; this.expiresAtElapsedMs=expires;
        }
    }

    /** Information shown on TV and Mobile before local parent confirmation. No invitation token. */
    public static final class Pending {
        public final String requestId, controllerId, label, verificationCode;
        private final byte[] key;
        Pending(String requestId,String controllerId,String label,String code,byte[] key) {
            this.requestId=requestId;this.controllerId=controllerId;this.label=label;
            this.verificationCode=code;this.key=key.clone();
        }
        public byte[] publicKeyDer() { return key.clone(); }
    }

    public static final class Rejected extends RuntimeException {
        Rejected() { super("Pairing request rejected"); }
    }

    private static final class Active {
        final String sessionId,pin;
        final long expires;
        final byte[] tokenHash;
        int failures;
        Pending pending;
        Active(String sessionId,String pin,long expires,byte[] tokenHash) {
            this.sessionId=sessionId;this.pin=pin;this.expires=expires;this.tokenHash=tokenHash.clone();
        }
    }

    public PairingCoordinator(String deviceId) { this(deviceId,new SecureRandom()); }
    PairingCoordinator(String deviceId,SecureRandom random) {
        this.deviceId=uuid(deviceId);this.random=Objects.requireNonNull(random);
    }

    /** Call only after parent authentication on the physical TV. Replaces previous pending session. */
    public synchronized Invitation begin(String tlsCertificateSha256,long elapsedNowMs) {
        if (!isHex(tlsCertificateSha256,64) || elapsedNowMs<0 || elapsedNowMs>Long.MAX_VALUE-INVITE_TTL_MS)
            throw new IllegalArgumentException("Invalid TV pairing identity/clock");
        byte[] secret=new byte[32];random.nextBytes(secret);
        String sessionId=UUID.randomUUID().toString();
        long expires=elapsedNowMs+INVITE_TTL_MS;
        active=new Active(sessionId,tlsCertificateSha256,expires,digest(secret));
        String token=hex(secret);Arrays.fill(secret,(byte)0);
        // Token is returned solely for displaying the local QR, never logged/persisted by the core.
        return new Invitation(deviceId,sessionId,tlsCertificateSha256,token,expires);
    }

    /** The phone must sign proof with its own P-256 private key. No auto-approval. */
    public synchronized Pending submit(String sessionId,String tokenHex,String label,
                                      byte[] publicKeyDer,byte[] proofSignature,long elapsedNowMs) {
        Active a=current(elapsedNowMs);
        if (a.pending!=null) throw new Rejected(); // one pending controller; no overwrite
        if (!a.sessionId.equals(sessionId) || !isHex(tokenHex,64)
            || !validLabel(label) || publicKeyDer==null || publicKeyDer.length<64 || publicKeyDer.length>256
            || proofSignature==null || proofSignature.length<8 || proofSignature.length>128) return rejected(a);
        // Freeze caller-provided arrays before checking the proof and retaining the key.
        publicKeyDer=publicKeyDer.clone();
        proofSignature=proofSignature.clone();
        byte[] rawToken=unhex(tokenHex);
        try {
            if (!MessageDigest.isEqual(a.tokenHash,digest(rawToken))) return rejected(a);
            ECPublicKey key=decodeP256(publicKeyDer);
            if (!Arrays.equals(key.getEncoded(),publicKeyDer)) return rejected(a);
            Signature verifier=Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(key);
            verifier.update(transcript(deviceId,a.sessionId,a.pin,rawToken,label,publicKeyDer));
            if (!verifier.verify(proofSignature)) return rejected(a);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return rejected(a);
        } finally {
            Arrays.fill(rawToken,(byte)0);
        }
        String controllerId=hex(digest(publicKeyDer));
        String code=verificationCode(deviceId,a.sessionId,controllerId,a.pin);
        a.pending=new Pending(UUID.randomUUID().toString(),controllerId,label,code,publicKeyDer);
        // Discard token hash immediately after a valid proof; pending cannot be replaced.
        Arrays.fill(a.tokenHash,(byte)0);
        return a.pending;
    }

    /** Only local authenticated UI may approve. Must show the exact pending label/code first. */
    public synchronized Pending approveLocally(String requestId,long elapsedNowMs,Registry registry) {
        Active a=current(elapsedNowMs);
        if(a.pending==null || !a.pending.requestId.equals(requestId)) throw new Rejected();
        Pending candidate=a.pending;
        // Consume first: even an uncertain registry failure requires a new local pairing session.
        cancelLocally();
        Objects.requireNonNull(registry).register(candidate.controllerId,candidate.label,candidate.publicKeyDer());
        return candidate;
    }

    public synchronized void cancelLocally() {
        if(active!=null) Arrays.fill(active.tokenHash,(byte)0);
        active=null;
    }

    private Active current(long now) {
        if(active==null || now<0 || now>=active.expires || now<active.expires-INVITE_TTL_MS) {
            cancelLocally();throw new Rejected();
        }
        return active;
    }

    private Pending rejected(Active a) {
        a.failures++;
        if(a.failures>=MAX_FAILURES) cancelLocally();
        throw new Rejected();
    }

    /** Shared proof transcript documented for future Flutter client. */
    public static byte[] signingBytes(Invitation invitation,String label,byte[] publicKeyDer) {
        Objects.requireNonNull(invitation);
        if(!validLabel(label) || publicKeyDer==null || publicKeyDer.length>256
                || !isHex(invitation.tokenHex,64)) throw new IllegalArgumentException("Invalid pairing input");
        byte[] token=unhex(invitation.tokenHex);
        try { return transcript(invitation.deviceId,invitation.sessionId,invitation.tlsCertificateSha256,token,label,publicKeyDer); }
        finally { Arrays.fill(token,(byte)0); }
    }

    private static byte[] transcript(String device,String session,String pin,byte[] token,String label,byte[] key) {
        // 32-bit big-endian length followed by each field; UTF-8 text; digest fields encoded hex.
        return fields(DOMAIN,device,session,pin,hex(digest(token)),label,hex(digest(key)));
    }

    private static String verificationCode(String device,String session,String controller,String pin) {
        byte[] hash=digest(fields(DOMAIN+":verify",device,session,controller,pin));
        long n=((hash[0]&255L)<<24)|((hash[1]&255L)<<16)|((hash[2]&255L)<<8)|(hash[3]&255L);
        return String.format(java.util.Locale.US,"%06d",n%1_000_000L);
    }

    private static byte[] fields(String... values) {
        try {
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            DataOutputStream data=new DataOutputStream(out);
            for(String value:values) { byte[] utf8=value.getBytes(StandardCharsets.UTF_8);data.writeInt(utf8.length);data.write(utf8); }
            data.flush();return out.toByteArray();
        } catch(IOException impossible) { throw new AssertionError(impossible); }
    }

    private static ECPublicKey decodeP256(byte[] der) throws GeneralSecurityException {
        java.security.PublicKey parsed=KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der));
        if(!(parsed instanceof ECPublicKey)) throw new GeneralSecurityException("Not an EC public key");
        ECPublicKey key=(ECPublicKey)parsed;
        AlgorithmParameters params=AlgorithmParameters.getInstance("EC");
        params.init(new ECGenParameterSpec("secp256r1"));
        ECParameterSpec expected=params.getParameterSpec(ECParameterSpec.class), actual=key.getParams();
        if(actual==null || !actual.getCurve().equals(expected.getCurve()) ||
            !actual.getGenerator().equals(expected.getGenerator()) ||
            !actual.getOrder().equals(expected.getOrder()) || actual.getCofactor()!=expected.getCofactor())
            throw new GeneralSecurityException("Wrong curve");
        return key;
    }

    private static boolean validLabel(String label) {
        if(label==null || label.trim().isEmpty() || label.length()>64 || label.getBytes(StandardCharsets.UTF_8).length>256) return false;
        for(int i=0;i<label.length();) {
            int cp=label.codePointAt(i), kind=Character.getType(cp);
            if(Character.isISOControl(cp) || kind==Character.FORMAT || kind==Character.SURROGATE) return false;
            i+=Character.charCount(cp);
        }
        return true;
    }
    private static String uuid(String v) {
        if(v==null || !v.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")||!UUID.fromString(v).toString().equals(v))
            throw new IllegalArgumentException("Invalid device UUID");
        return v;
    }
    private static boolean isHex(String s,int length) { return s!=null && s.length()==length && s.matches("[0-9a-f]+"); }
    private static byte[] unhex(String s) {
        byte[] out=new byte[s.length()/2];
        for(int i=0;i<out.length;i++) out[i]=(byte)((Character.digit(s.charAt(i*2),16)<<4)|Character.digit(s.charAt(i*2+1),16));
        return out;
    }
    private static byte[] digest(byte[] data) {
        try {return MessageDigest.getInstance("SHA-256").digest(data);}
        catch(GeneralSecurityException impossible){throw new AssertionError(impossible);}
    }
    private static String hex(byte[] data) {
        StringBuilder s=new StringBuilder(data.length*2);
        for(byte b:data)s.append(Character.forDigit((b>>4)&15,16)).append(Character.forDigit(b&15,16));
        return s.toString();
    }
}
