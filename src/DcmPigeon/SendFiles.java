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
import java.util.Date;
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
    
    // Константы статусов отправки
    private static final int STATUS_PENDING = 0;    // Ожидает отправки
    private static final int STATUS_SENT = 1;       // Успешно отправлен
    private static final int STATUS_ERROR = 2;      // Ошибка при отправке
    private static final int STATUS_MISSING = 3;    // Файл не найден
    
    public SendFiles(DcmPigeon frame) {
        this.frame = frame;
    }
    
    private void markFileAsSent(int fileId) {
        updateFileStatus(fileId, STATUS_SENT, null);
    }

    private void markFileAsError(int fileId, String errorMessage) {
        updateFileStatus(fileId, STATUS_ERROR, errorMessage);
    }

    private void markFileAsMissing(int fileId, String fileName) {
        updateFileStatus(fileId, STATUS_MISSING, "Файл не найден: " + fileName);
    }
    
    private void updateFileStatus(int fileId, int status, String errorMessage) {
        try (Connection conn = DriverManager.getConnection(frame.dbUrl)){
            String sql = "UPDATE files SET send = ?";
            if (errorMessage != null) {
                sql += ", error_msg = ?";
            }
            sql += " WHERE id = ?";
            PreparedStatement stmt = conn.prepareStatement(sql);
            stmt.setInt(1, status);
            int paramIndex = 2;
            if (errorMessage != null) {
                stmt.setString(paramIndex, errorMessage);
                paramIndex++;
            }
            stmt.setInt(paramIndex, fileId);
            stmt.executeUpdate();
        } catch (SQLException ex) {
            publish("\nОшибка при обновлении статуса файла ID " + fileId + ": " + ex.getMessage());
        }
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
            publish("\nSendFiles, Ошибка запроса sql: " + ex.getMessage());
            return false;
        }

        int n = dfiles.size();
        publish("\n\nПодлежат отправке на pacs - " + n);
        Thread.sleep(200);

        int successCount = 0;
        int errorCount = 0;
        int missingCount = 0;

        List<Property> params = new ArrayList<>();//пустой список параметров сжатия

        for(int i = 0; i < n; i++){//для каждого подлежащего отправке файла
            // Проверяем, не была ли отменена задача
            if (isCancelled()) {
                publish("\nЗадача отправки файлов была отменена");
                return false;
            }
            DicomFile dicomFile = dfiles.get(i);
            int fileId = dicomFile.getId();
            String fileName = dicomFile.getName();

            if(!frame.lic){//проверка лицензии
                Calendar cal1 = Calendar.getInstance();
                Calendar cal2 = Calendar.getInstance();
                cal2.setTime(frame.date3);
                cal2.add(Calendar.DAY_OF_MONTH, -1);
                if(frame.counter > 20 && cal1.after(cal2)){
                    publish("\n\nПробная версия.\nПревышено количество файлов в сутки.\nНе найден файл лицензии license.\n\nОжидание...");
                    Thread.sleep(frame.rep);
                    return true;
                }
            }

            // Проверка существования файла перед обработкой
            File src = new File(fileName);
            if (!src.exists()) {
                publish("\nФайл не найден, пропускаем: " + fileName);
                markFileAsMissing(fileId, fileName);
                missingCount++;
                continue; // Переходим к следующему файлу
            }

            // Проверка доступности файла для чтения
            if (!src.canRead()) {
                publish("\nФайл недоступен для чтения: " + fileName);
                markFileAsError(fileId, "Файл недоступен для чтения");
                errorCount++;
                continue; // Переходим к следующему файлу
            }

            //чтение файла
            try{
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
                if(frame.tagDel != null && frame.tagDel.length > 0 && !frame.tagDel[0].isEmpty()){//удаление требуемых тегов (кроме тегов из fmi)
                    String dt = deleteTags(dataset);
                    if(dt!=null){
                        publish(dt);
                        markFileAsError(fileId, dt);
                        errorCount++;
                        continue;
                    }
                }
                if(frame.tagRep != null && frame.tagRep.length > 0 && !frame.tagRep[0].isEmpty()){//замена требуемых тегов (кроме тегов fmi)
                    String rt = replaceTags(dataset);
                    if(rt!=null){
                        publish(rt);
                        markFileAsError(fileId, rt);
                        errorCount++;
                        continue;
                    }
                }
                if(frame.uiGen.equals("on")){//генерация идентификаторов
                    uiGen(dataset);
                }
                if(!frame.risName.equals("")&&!frame.risUrl.equals("")){//запрост patientId из РИС и замена PatientId и IssuerOfPatientId
                    String ris = risPatientId(dataset);
                    if(ris!=null){
                        publish(ris);
                        // Не помечаем как ошибку, продолжаем отправку
                    }
                }

                //передача файла на pacs
                StoreSCU store = new StoreSCU(frame.lhost, frame.lport, frame.lae, frame.rhost, frame.rport, frame.rae, 0);
                store.setAttributes(dataset);
                String st = store.store();

                //отметка в базе о результатах передачи файла
                if(st.equals("0")){//если файл передан, то ставим отметку в базе данных (0000,0900) US [0] Status
                    markFileAsSent(fileId);
                    frame.counter++; //счетчик переданных файлов
                    successCount++;
                }else{
                    publish("\nstatus: " + st + " для файла: " + fileName);
                    markFileAsError(fileId, "Ошибка отправки на PACS: " + st);
                    errorCount++;
                }

            } catch(IOException|NullPointerException ex){
                publish("\nОшибка обработки файла " + fileName + ": " + ex.getMessage());
                markFileAsError(fileId, "Ошибка обработки: " + ex.getMessage());
                errorCount++;
                // Продолжаем со следующим файлом, не прерывая цикл
            }

            //сообщение для progress bar
            setProgress((i+1)*100/n);
            publish();
        }

        setProgress(100);
        publish("\n\nИтоги отправки:");
        publish("\nУспешно отправлено: " + successCount);
        publish("\nС ошибками: " + errorCount);
        publish("\nФайлы не найдены: " + missingCount);
        publish("\nВсего обработано: " + (successCount + errorCount + missingCount) + " из " + n);
        publish("\n\nОжидание...");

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
                frame.jProgressBar1.setValue(0);
                frame.jTextArea1.setText("");
                frame.jProgressBar1.setIndeterminate(true);
                SwingWorker findFiles = new FindFiles(frame);
                findFiles.execute();
            }else{
                frame.jTextArea1.append("\n\nРабота прервана критической ошибкой");
            }
        } catch (InterruptedException | ExecutionException ex) {
            frame.jTextArea1.append("\n"+ ex.getMessage());
        }
    }
    
    private void decodeTags(Attributes dataset) throws IOException{//перекодировка и замена атрибутов
        String sourceCharset = frame.fromcs;
        String targetCharset;
        // Определяем целевую кодировку
        switch(frame.tocs) {
            case "ISO_IR 192": targetCharset = "UTF-8"; break;
            case "ISO_IR 144": targetCharset = "ISO-8859-5"; break;
            default: return;
        }
        if (sourceCharset == null || sourceCharset.isEmpty()) {
            return;
        }
        try {
            // Массив тегов для перекодировки с их VR типами
            int[] tagsToDecode = {
                Tag.PatientID, Tag.PatientName, Tag.PatientSex, Tag.PatientAddress,
                Tag.PatientComments, Tag.InstitutionName, Tag.InstitutionAddress,
                Tag.StationName, Tag.ManufacturerModelName, Tag.Manufacturer,
                Tag.ReferringPhysicianName, Tag.EthnicGroup
            };

            VR[] correspondingVRs = {
                VR.LO, VR.PN, VR.CS, VR.LO, VR.LT, VR.LO, VR.ST,
                VR.SH, VR.LO, VR.LO, VR.PN, VR.SH
            };
            for (int i = 0; i < tagsToDecode.length; i++) {
                int tag = tagsToDecode[i];
                VR vr = correspondingVRs[i];
                if (dataset.getBytes(tag) != null) {
                    String original = new String(dataset.getBytes(tag), sourceCharset);
                    dataset.setString(tag, vr, original);
                    dataset.setBytes(tag, vr, original.getBytes(targetCharset));
                }
            }
            // Устанавливаем целевую кодировку
            dataset.setString(Tag.SpecificCharacterSet, VR.CS, frame.tocs);
            dataset.setSpecificCharacterSet(frame.tocs);
        } catch (IOException ex) {
            throw new IOException("Ошибка перекодировки тегов: " + ex.getMessage(), ex);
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
        // Добавьте проверки на null
        String patientName = dataset.getString(Tag.PatientName);
        if(patientName == null) {
            patientName = "Unknown";
        }
        
        Date studyDate = dataset.getDate(Tag.StudyDate);
        if(studyDate == null) {
            studyDate = new Date(); // текущая дата как fallback
        }

        Date studyTime = dataset.getDate(Tag.StudyTime);
        if(studyTime == null) {
            studyTime = new Date(); // текущее время как fallback
        }

        SimpleDateFormat date = new SimpleDateFormat("ddMMyyyy");
        SimpleDateFormat time = new SimpleDateFormat("HHmmss");

        String uid = "1.2.840.10008.1." + abs(patientName.hashCode()) + "." + date.format(studyDate);
        String uid1 = uid + "." + time.format(studyTime) + "." + String.valueOf(Math.round(Math.random()*1000));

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
        HttpURLConnection conn = null;
        try{    
            URL url = new URL(frame.risUrl);
            conn = (HttpURLConnection) url.openConnection();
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
        }finally{
            if (conn != null) {
                conn.disconnect();
            }
        }
    }
}
