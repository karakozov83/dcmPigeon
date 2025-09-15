/*
 * @author Алексей Каракозов
 * 
 * 
 */
package DcmPigeon;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.security.InvalidKeyException;
import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.Signature;
import java.security.SignatureException;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

/**
 *
 * @author Алексей
 */
public class Check {
    DcmPigeon frame;
    public Check(DcmPigeon frame) {
        this.frame = frame;
    }
    private List<String> getMacs(){//---получение МАС-адресов
        List<String> macs = new ArrayList<>();
        try {
            Enumeration networkInterfaces = NetworkInterface.getNetworkInterfaces();
            while (networkInterfaces.hasMoreElements()) {
                NetworkInterface ni = (NetworkInterface) networkInterfaces.nextElement();
                if(!ni.isVirtual()&ni.isUp()){
                byte[] hardwareAddress = ni.getHardwareAddress();
                if (hardwareAddress != null) {
                    String[] hexadecimalFormat = new String[hardwareAddress.length];
                    for (int i = 0; i < hardwareAddress.length; i++) {
                        hexadecimalFormat[i] = String.format("%02X", hardwareAddress[i]);
                    }
                macs.add(String.join("-", hexadecimalFormat));
                }
                }
            }
            
        } catch (SocketException ex) {
            return null;
        }   
        return macs;
    }
    
    private String genRegNum(String mac){//код из МАС
        return String.valueOf(String.join("-", mac).hashCode()).replace("-", "");
    }
    public String getRegNum(){//МАС первого интерфейса в качестве регистр номера.
        List<String> macs = getMacs();
        if(macs!=null&&!macs.isEmpty()){
            return genRegNum(macs.get(0));
        }
        return null;
    }
    
    public Boolean checkNum(){
        File file = new File(frame.root + "license");
        try{
            try (FileInputStream in = new FileInputStream(file)) {
                String str="";
                int i;
                while((i=in.read())!='k'){
                    str+=(char)i;
                }
                if(str.equals("lic")){//шифрованные ключи java и php
                    in.skip(2);
                    byte[] c = new byte[in.available()];//шифр
                    in.read(c);
                    AesCipher dec = AesCipher.decrypt("26kozQaKwRuNJ24t", new String(c,"UTF-8"));
                    return dec.getData().equals(getRegNum());
                }else{//старые лицензии java
                    byte[] k = new byte[Integer.parseInt(str)];//ключ
                    in.skip(2);
                    in.read(k);
                    byte[] s = new byte[in.available()];//подпись
                    in.read(s);
                    KeyFactory kf = KeyFactory.getInstance("DSA"); // or "EC" or whatever
                    PublicKey publicKey = kf.generatePublic(new X509EncodedKeySpec(k));
                    Signature signature = Signature.getInstance("SHA256WithDSA");
                    signature.initVerify(publicKey);
                    signature.update(getRegNum().getBytes());
                    return signature.verify(s);
                }
            }
        }catch(IOException | NumberFormatException | InvalidKeyException | NoSuchAlgorithmException | SignatureException | InvalidKeySpecException ex){
            return false;
        }
    }
    
}
