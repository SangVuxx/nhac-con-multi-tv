import vn.nhaccon.multitv.tv.pairing.PairingCoordinator;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import java.util.*;

public class PairingTest {
    static final String DEVICE="f13696c1-8173-491f-bfbd-e17bc2185249";
    static final String PIN=String.join("",Collections.nCopies(64,"a"));
    static final long START=1000L;
    static int passed=0;
    interface Action {void run() throws Exception;}
    static void test(String name,Action a)throws Exception{a.run();passed++;System.out.println("PASS "+name);}
    static void check(boolean b){if(!b)throw new AssertionError();}
    static void rejected(Action a)throws Exception{
        try{a.run();}catch(PairingCoordinator.Rejected e){return;}throw new AssertionError("Expected rejection");
    }
    static KeyPair keys(String curve)throws Exception{
        KeyPairGenerator gen=KeyPairGenerator.getInstance("EC");gen.initialize(new ECGenParameterSpec(curve));return gen.generateKeyPair();
    }
    static byte[] proof(PairingCoordinator.Invitation invite,String label,KeyPair key)throws Exception{
        Signature s=Signature.getInstance("SHA256withECDSA");s.initSign(key.getPrivate());
        s.update(PairingCoordinator.signingBytes(invite,label,key.getPublic().getEncoded()));return s.sign();
    }
    static PairingCoordinator.Pending submit(PairingCoordinator c,PairingCoordinator.Invitation i,String label,KeyPair keys,long now)throws Exception{
        return c.submit(i.sessionId,i.tokenHex,label,keys.getPublic().getEncoded(),proof(i,label,keys),now);
    }
    public static void main(String[] args)throws Exception{
        test("token has 256 bits and independent sessions",()->{
            PairingCoordinator c=new PairingCoordinator(DEVICE);
            PairingCoordinator.Invitation first=c.begin(PIN,START),next=c.begin(PIN,START+1);
            check(first.tokenHex.matches("[0-9a-f]{64}"));check(!first.tokenHex.equals(next.tokenHex));
            check(!first.sessionId.equals(next.sessionId));check(first.expiresAtElapsedMs==START+120000L);
        });
        test("proof alone is not approved; local confirmation persists exact key",()->{
            PairingCoordinator c=new PairingCoordinator(DEVICE);PairingCoordinator.Invitation i=c.begin(PIN,START);KeyPair key=keys("secp256r1");
            PairingCoordinator.Pending p=submit(c,i,"Điện thoại bố",key,START+10);check(p.verificationCode.matches("[0-9]{6}"));
            List<String> ids=new ArrayList<>();
            rejected(()->c.approveLocally("other",START+11,(a,b,d)->ids.add(a)));
            check(ids.isEmpty());
            c.approveLocally(p.requestId,START+12,(a,b,d)->{
                check(a.equals(p.controllerId));check(b.equals("Điện thoại bố"));check(Arrays.equals(d,key.getPublic().getEncoded()));ids.add(a);
            });
            check(ids.size()==1);rejected(()->c.approveLocally(p.requestId,START+13,(a,b,d)->ids.add(a)));
        });
        test("wrong token denied and cannot register",()->{
            PairingCoordinator c=new PairingCoordinator(DEVICE);PairingCoordinator.Invitation i=c.begin(PIN,START);KeyPair k=keys("secp256r1");
            String bad=(i.tokenHex.charAt(0)=='0'?"1":"0")+i.tokenHex.substring(1);
            rejected(()->c.submit(i.sessionId,bad,"Parent",k.getPublic().getEncoded(),proof(i,"Parent",k),START+1));
            check(submit(c,i,"Parent",k,START+2)!=null);
        });
        test("phoney signature and modified label denied",()->{
            PairingCoordinator c=new PairingCoordinator(DEVICE);PairingCoordinator.Invitation i=c.begin(PIN,START);
            KeyPair a=keys("secp256r1"),b=keys("secp256r1");
            rejected(()->c.submit(i.sessionId,i.tokenHex,"Parent",a.getPublic().getEncoded(),proof(i,"Parent",b),START+1));
            rejected(()->c.submit(i.sessionId,i.tokenHex,"Changed",a.getPublic().getEncoded(),proof(i,"Parent",a),START+2));
        });
        test("wrong curve rejected",()->{
            PairingCoordinator c=new PairingCoordinator(DEVICE);PairingCoordinator.Invitation i=c.begin(PIN,START);KeyPair k=keys("secp384r1");
            rejected(()->submit(c,i,"Parent",k,START+1));
        });
        test("invitation expires at deadline",()->{
            PairingCoordinator c=new PairingCoordinator(DEVICE);PairingCoordinator.Invitation i=c.begin(PIN,START);KeyPair k=keys("secp256r1");
            rejected(()->submit(c,i,"Parent",k,START+120000L));
        });
        test("pending expires before local confirmation",()->{
            PairingCoordinator c=new PairingCoordinator(DEVICE);PairingCoordinator.Invitation i=c.begin(PIN,START);
            PairingCoordinator.Pending p=submit(c,i,"Parent",keys("secp256r1"),START+1);
            rejected(()->c.approveLocally(p.requestId,START+120000L,(a,b,d)->{throw new AssertionError();}));
        });
        test("first proof locks pending, second cannot overwrite",()->{
            PairingCoordinator c=new PairingCoordinator(DEVICE);PairingCoordinator.Invitation i=c.begin(PIN,START);
            PairingCoordinator.Pending p=submit(c,i,"Dad",keys("secp256r1"),START+1);
            rejected(()->submit(c,i,"Other",keys("secp256r1"),START+2));
            c.approveLocally(p.requestId,START+3,(a,b,d)->check(b.equals("Dad")));
        });
        test("rate limit closes after five failures",()->{
            PairingCoordinator c=new PairingCoordinator(DEVICE);PairingCoordinator.Invitation i=c.begin(PIN,START);KeyPair k=keys("secp256r1");
            for(int j=0;j<5;j++)rejected(()->c.submit(i.sessionId,"bad","Parent",k.getPublic().getEncoded(),new byte[64],START+1));
            rejected(()->submit(c,i,"Parent",k,START+2));
        });
        test("new session and cancel invalidate old invitation",()->{
            PairingCoordinator c=new PairingCoordinator(DEVICE);PairingCoordinator.Invitation old=c.begin(PIN,START),fresh=c.begin(PIN,START+1);
            KeyPair k=keys("secp256r1");rejected(()->submit(c,old,"Parent",k,START+2));
            PairingCoordinator.Pending p=submit(c,fresh,"Parent",k,START+3);c.cancelLocally();
            rejected(()->c.approveLocally(p.requestId,START+4,(a,b,d)->{throw new AssertionError();}));
        });
        test("registry failure does not approve or retry same invitation",()->{
            PairingCoordinator c=new PairingCoordinator(DEVICE);PairingCoordinator.Invitation i=c.begin(PIN,START);
            PairingCoordinator.Pending p=submit(c,i,"Parent",keys("secp256r1"),START+1);
            try{c.approveLocally(p.requestId,START+2,(a,b,d)->{throw new IllegalStateException("db");});throw new AssertionError();}
            catch(IllegalStateException expected){}
            rejected(()->c.approveLocally(p.requestId,START+3,(a,b,d)->{throw new AssertionError();}));
        });
        test("public key exposed only as defensive copies",()->{
            PairingCoordinator c=new PairingCoordinator(DEVICE);PairingCoordinator.Invitation i=c.begin(PIN,START);
            KeyPair k=keys("secp256r1");PairingCoordinator.Pending p=submit(c,i,"Parent",k,START+1);
            byte[] leaked=p.publicKeyDer();Arrays.fill(leaked,(byte)0);
            c.approveLocally(p.requestId,START+2,(a,b,d)->check(Arrays.equals(d,k.getPublic().getEncoded())));
        });
        test("ambiguous control labels rejected",()->{
            PairingCoordinator c=new PairingCoordinator(DEVICE);PairingCoordinator.Invitation i=c.begin(PIN,START);
            KeyPair k=keys("secp256r1");
            rejected(()->c.submit(i.sessionId,i.tokenHex,"Parent\u202e",k.getPublic().getEncoded(),new byte[64],START+1));
            rejected(()->c.submit(i.sessionId,i.tokenHex,"Parent\nOther",k.getPublic().getEncoded(),new byte[64],START+2));
        });
        System.out.println(passed+" JVM pairing tests passed");
    }
}
