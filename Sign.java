import com.android.apksig.*; import java.io.*; import java.security.*; import java.security.cert.X509Certificate; import java.util.*;
import java.util.zip.*;
public class Sign { public static void main(String[] a) throws Exception {
  KeyStore k=KeyStore.getInstance("JKS"); char[] p="glasscenter".toCharArray(); try(InputStream i=new FileInputStream(a[2])){k.load(i,p);}
  ApkSigner.SignerConfig c=new ApkSigner.SignerConfig.Builder("k",(PrivateKey)k.getKey("k",p),List.of((X509Certificate)k.getCertificate("k"))).build();
  new ApkSigner.Builder(List.of(c)).setInputApk(new File(a[0])).setOutputApk(new File(a[1])).setV1SigningEnabled(true).setV2SigningEnabled(true).setV3SigningEnabled(true).build().sign();
  ApkVerifier.Result r=new ApkVerifier.Builder(new File(a[1])).build().verify();
  System.out.println("verified="+r.isVerified()+" v2="+r.isVerifiedUsingV2Scheme()+" v3="+r.isVerifiedUsingV3Scheme()+" "+r.getErrors());
}}
