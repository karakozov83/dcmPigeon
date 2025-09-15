/*
 * @author Алексей Каракозов
 * 
 * 
 */
package DcmPigeon;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import static java.lang.Math.abs;
import java.lang.reflect.Field;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.concurrent.ExecutionException;
import javax.swing.SwingWorker;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.imageio.codec.Compressor;
import org.dcm4che3.imageio.codec.Decompressor;
import org.dcm4che3.io.DicomInputStream;
import org.dcm4che3.util.Property;

/**
 *
 * @author Алексей
 */
public class SendFiles extends SwingWorker<Boolean, String>{
    DcmPigeon frame;
    
    public SendFiles(DcmPigeon frame) {
        this.frame = frame;
    }
    
    @Override
    protected Boolean doInBackground() throws Exception {
        //получение из базы данных списка непереданных файлов
        ArrayList<DicomFile> dfiles = new ArrayList<>();//массив файлов для передачи
        try (Connection conn = DriverManager.getConnection(frame.dbUrl)){
                PreparedStatement stmt = conn.prepareStatement("SELECT id, name FROM files WHERE ((send IS null) OR (send = 0));");
                ResultSet rs = stmt.executeQuery();
                if(rs.isBeforeFirst()){
                    while(rs.next()){
                        DicomFile f = new DicomFile(rs.getInt("id"),rs.getString("name"));
                        dfiles.add(f);
                    }
                }
        } catch (SQLException ex) {
            publish("\nSenedFiles, Ошибка запроса sql: " + ex.getMessage());
        }
        int n = dfiles.size();
        publish("\n\nПодлежат отправке на pacs - " + n);
        Thread.sleep(200);
        List<Property> params = new ArrayList<>();//пустой список параметров сжатия
        for(int i=0;i<n;i++){//для каждого подлежащего отправке файла
            if(!frame.lic){//проверка лицензии
                Calendar cal1 = Calendar.getInstance();
                Calendar cal2 = Calendar.getInstance();
                cal2.setTime(frame.date3);
                cal2.add(Calendar.DAY_OF_MONTH, -1);
                if(frame.counter>20&&cal1.after(cal2)){
                    publish("\n\nПробная версия.\nПревышено количество файлов в сутки.\nНе найден файл лицензии license.\n\nОжидание...");
                    Thread.sleep(frame.rep);
                    return true;
                }
            }
            //чтение файла
            try{
                File src = new File(dfiles.get(i).getName());
                DicomInputStream dis = new DicomInputStream(src);//чтение файла
                dis.setIncludeBulkData(DicomInputStream.IncludeBulkData.URI);
                Attributes dataset = dis.readDataset();
                try{
                    String bd = dataset.getString(Tag.PatientBirthDate);
                    if(bd==null||bd.length()<8)dataset.setString(Tag.PatientBirthDate, VR.DA, "19000101");
                }catch(NullPointerException ex){
                    dataset.setString(Tag.PatientBirthDate, VR.DA, "19000101");
                }
                if(!frame.imgEnc.equals("off")){//сжатие изображения если требуется
                    switch(frame.imgEnc){
                        case "jpll":
                            Compressor compressor = new Compressor(dataset, dis.getTransferSyntax());
                            compressor.compress(UID.JPEGLosslessSV1, params.toArray(new Property[params.size()]));
                            dataset.setString(Tag.TransferSyntaxUID, VR.UI, UID.JPEGLosslessSV1);
                        break;
                        case "dec":
                        default:
                            Decompressor decompressor = new Decompressor(dataset, dis.getTransferSyntax());
                            decompressor.decompress();
                            dataset.setString(Tag.TransferSyntaxUID, VR.UI, UID.ExplicitVRLittleEndian);
                        break;
                    }
                }
                if(dataset.getString(Tag.TransferSyntaxUID)==null)dataset.setString(Tag.TransferSyntaxUID, VR.UI, UID.ExplicitVRLittleEndian);
                
                if(frame.tagEnc.equals("on")){//перекодировка кирилицы в iso-ir-192 (utf-8)
                    decodeTags(dataset);
                }
                if(!frame.tagDel[0].equals("")){//удаление требуемых тегов (кроме тегов из fmi)
                    String dt = deleteTags(dataset);
                    if(dt!=null){publish(dt);}
                }
                if(!frame.tagRep[0].equals("")){//замена требуемых тегов (кроме тегов fmi)
                    String rt = replaceTags(dataset);
                    if(rt!=null){publish(rt);}
                }
                if(frame.uiGen.equals("on")){//генерация идентификаторов
                    uiGen(dataset);
                }
                if(!frame.risName.equals("")&&!frame.risUrl.equals("")){//запрост patientId из РИС и замена PatientId и IssuerOfPatientId
                    String ris = risPatientId(dataset);
                    if(ris!=null){publish(ris);}
                }
                //передача файла на pacs
                StoreSCU store = new StoreSCU(frame.lhost, frame.lport, frame.lae, frame.rhost, frame.rport, frame.rae, 0);
                store.setAttributes(dataset);
                String st = store.store();
                //отметка в базе о результатах передачи файла
                try (Connection conn = DriverManager.getConnection(frame.dbUrl)){
                    PreparedStatement stmt = conn.prepareStatement("UPDATE files SET send=? WHERE (id=?);");
                    if(st.equals("0")){//если файл передан, то ставим отметку в базе данных (0000,0900) US [0] Status
                        stmt.setInt(1, 1);
                        frame.counter++; //счетчик переданных файлов
                    }else{
                        publish("\nstatus: " + st + "\nПроверьте параметры соединения!");
                        stmt.setInt(1, 0);
                    }
                    stmt.setInt(2, dfiles.get(i).getId());
                    stmt.executeUpdate();
                } catch (SQLException ex) {
                    publish("\nОшибка при отметке об отправке файла: "+ex.getMessage());    
                }
                //--------------------------------------------
            }catch(IOException|NullPointerException ex){
                publish("\n"+ex.getMessage()+"\n\nОжидание...");
                Thread.sleep(frame.rep);//=rep ожидание выставляем в милисекундах от заданного в настройках
                return false;
            }
            //сообщение для progress bar
            setProgress((i+1)*100/n);
            publish();
            
        }
        setProgress(100);
        publish("\nОтправлено файлов: " + n + "\n\nОжидание...");
        Thread.sleep(frame.rep);//=rep ожидание выставляем в милисекундах от заданного в настройках
        return true;
    }

    @Override
    protected void process(List<String> chunks) {
        chunks.forEach((String msg)->{
            frame.jTextArea1.append(msg);
        });
        frame.jProgressBar1.setValue(getProgress());
    }

    @Override
    protected void done() {
        try {
            if(get()){
                //даты обнулены сразу после прочтения в FindFiles
                //frame.date1 = null;//обнуляем переменные начальной и конечной даты
                //frame.date2 = null;//тогда следующий цикл будет искать только новые файлы на основе запроса из БД
                frame.jProgressBar1.setValue(0);
                frame.jTextArea1.setText("");
                frame.jProgressBar1.setIndeterminate(true);
                SwingWorker findFiles = new FindFiles(frame);
                findFiles.execute();
            }else{
                frame.jTextArea1.append("\n\nРабота прервана ошибкой");
            }
        } catch (InterruptedException | ExecutionException ex) {
            frame.jTextArea1.append("\n"+ ex.getMessage());
        }
    }
    
    private void decodeTags(Attributes dataset) throws IOException{//перекодировка и замена атрибутов
        String cs = frame.fromcs;
        String c = null;
        //перекодировка из frame.fromcs:
        //String cs = "WINDOWS-1251";
        //String cs = "ISO-8859-5";
        //в ISO_IR 144 или ISO_IR 192
        //String c = "ISO-8859-5";
        //String c = "UTF-8";
        switch(frame.tocs){
            case "ISO_IR 192": c = "UTF-8"; break;
            case "ISO_IR 144": c = "ISO-8859-5"; break;
        }
        if(c!=null){
            if(dataset.getBytes(Tag.PatientID)!=null)dataset.setBytes(Tag.PatientID, VR.LO, new String(dataset.getBytes(Tag.PatientID),cs).getBytes(c));
            if(dataset.getBytes(Tag.PatientName)!=null)dataset.setBytes(Tag.PatientName, VR.PN, new String(dataset.getBytes(Tag.PatientName),cs).getBytes(c));
            if(dataset.getBytes(Tag.PatientSex)!=null)dataset.setBytes(Tag.PatientSex, VR.CS, new String(dataset.getBytes(Tag.PatientSex), cs).getBytes(c));
            if(dataset.getBytes(Tag.PatientAddress)!=null)dataset.setBytes(Tag.PatientAddress, VR.LO, new String(dataset.getBytes(Tag.PatientAddress), cs).getBytes(c));
            if(dataset.getBytes(Tag.PatientComments)!=null)dataset.setBytes(Tag.PatientComments, VR.LT, new String(dataset.getBytes(Tag.PatientComments), cs).getBytes(c));
            if(dataset.getBytes(Tag.InstitutionName)!=null)dataset.setBytes(Tag.InstitutionName, VR.LO, new String(dataset.getBytes(Tag.InstitutionName), cs).getBytes(c));
            if(dataset.getBytes(Tag.InstitutionAddress)!=null)dataset.setBytes(Tag.InstitutionAddress, VR.ST, new String(dataset.getBytes(Tag.InstitutionAddress), cs).getBytes(c));
            if(dataset.getBytes(Tag.StationName)!=null)dataset.setBytes(Tag.StationName, VR.SH, new String(dataset.getBytes(Tag.StationName), cs).getBytes(c));
            if(dataset.getBytes(Tag.ManufacturerModelName)!=null)dataset.setBytes(Tag.ManufacturerModelName, VR.LO, new String(dataset.getBytes(Tag.ManufacturerModelName), cs).getBytes(c));
            if(dataset.getBytes(Tag.Manufacturer)!=null)dataset.setBytes(Tag.Manufacturer, VR.LO, new String(dataset.getBytes(Tag.Manufacturer), cs).getBytes(c));
            if(dataset.getBytes(Tag.ReferringPhysicianName)!=null)dataset.setBytes(Tag.ReferringPhysicianName, VR.PN, new String(dataset.getBytes(Tag.ReferringPhysicianName), cs).getBytes(c));
            if(dataset.getBytes(Tag.EthnicGroup)!=null)dataset.setBytes(Tag.EthnicGroup, VR.SH, new String(dataset.getBytes(Tag.EthnicGroup), cs).getBytes(c));
            dataset.setString(Tag.SpecificCharacterSet, VR.CS, frame.tocs);
            dataset.setSpecificCharacterSet(frame.tocs);
        }
    }
    
    private String deleteTags(Attributes dataset){
        for(String tag: frame.tagDel){
            try {
                Tag tags = new Tag();
                Field field = Tag.class.getDeclaredField(tag);
                field.setAccessible(true);
                dataset.remove((int)field.get(tags));
            } catch (NoSuchFieldException|SecurityException|IllegalArgumentException|IllegalAccessException ex) {
                return "Ошибка удаления тегов" + String.join(",", tag);
            }
        }
        return null;
    }

    private String replaceTags(Attributes dataset) {
        for(String tag: frame.tagRep){
            String s[] = tag.split(":");
            if(s.length==2){
            try {
                Tag tags = new Tag();
                Field field = Tag.class.getDeclaredField(s[0]);
                field.setAccessible(true);
                switch(s[0]){
                    case "InstitutionName":
                        dataset.setString((int)field.get(tags), VR.LO, s[1]);
                    break;
                    case "InstitutionAdress":
                        dataset.setString((int)field.get(tags), VR.ST, s[1]);
                    break;
                    case "StationName":
                        dataset.setString((int)field.get(tags), VR.SH, s[1]);
                    break;
                    case "BodyPartExamined":
                        dataset.setString((int)field.get(tags), VR.CS, s[1]);
                    break;
                    default:
                        return "Неверный тег для замены: " + s[0] + "\\nДоступные теги: InstitutionName, InstitutionAdress, StationName";
                }
            } catch (NoSuchFieldException|SecurityException|IllegalArgumentException|IllegalAccessException ex) {
                return "Ошибка замены тегов: " + String.join(",", s);
            }
            }else{
                return "Неверное значение для замены: " + String.join(":", s);
            }
        }
        return null;
    }

    private void uiGen(Attributes dataset){
        SimpleDateFormat date = new SimpleDateFormat("ddMMyyyy");
        SimpleDateFormat time = new SimpleDateFormat("HHmmss");
        String uid, uid1;
        uid = "1.2.840.10008.1." + abs(dataset.getString(Tag.PatientName).hashCode()) + "." + date.format(dataset.getDate(Tag.StudyDate));
        uid1 = uid + "." + time.format(dataset.getDate(Tag.StudyTime))+ "." + String.valueOf(Math.round(Math.random()*1000));
        byte c[] = uid.getBytes();
        if ( c.length % 2 != 0 ){//дополнить до четного числа байтов
            byte c1[] = new byte[c.length+1];
            System.arraycopy(c, 0, c1, 0, c.length);
            c1[c.length]=0b0;
            uid = new String(c1);
        }
        dataset.setString(Tag.SeriesInstanceUID, VR.UI, uid);
        dataset.setString(Tag.StudyInstanceUID, VR.UI, uid);
        byte b[] = uid1.getBytes();
        if ( b.length % 2 != 0 ){//дополнить до четного числа байтов
            byte b1[] = new byte[b.length+1];
            System.arraycopy(b, 0, b1, 0, b.length);
            b1[b.length]=0b0;
            uid1 = new String(b1);
        }
        dataset.setString(Tag.SOPInstanceUID, VR.UI, uid1);
    }
    
    private String risPatientId(Attributes dataset){
        String bd = dataset.getString(Tag.PatientBirthDate);
        String name = dataset.getString(Tag.PatientName);
        if(name==null||bd==null)return null;
        try{    
            URL url = new URL(frame.risUrl);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(10000);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            conn.setDoOutput(true);
            conn.connect();
            String out = "&action=" + URLEncoder.encode("getid","UTF-8");
            out += "&fio=" + URLEncoder.encode(name,"UTF-8");
            out += "&bdate=" + URLEncoder.encode(bd.substring(0, 4)+"-"+bd.substring(4,6)+"-"+bd.substring(6),"UTF-8");
            try(OutputStream os = conn.getOutputStream()) {
                os.write(out.getBytes("UTF-8"));
            }
            BufferedReader in = new BufferedReader(new InputStreamReader(conn.getInputStream(),"UTF-8"));
            StringBuilder content = new StringBuilder();
            String input;
            while((input = in.readLine())!=null){
                content.append(input);
            }
            String id = content.toString();
            if(id!=null&&id.length()>0){
                //if(id.chars().allMatch(Character::isDigit)&&!id.equals("0")){
                if(!id.equals("0")&&!id.contains("INFO")){
                dataset.setString(Tag.PatientID, VR.LO, id);
                dataset.setString(Tag.IssuerOfPatientID, VR.LO, frame.risName);
                }
            }
            return null;
        }catch(IOException|NullPointerException ex){
            return "\nОшибка связи с РИС: " + ex.getMessage();
        }
    }
}
