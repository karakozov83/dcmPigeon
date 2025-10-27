/*
 * @author Алексей Каракозов
 * 
 * 
 */
package DcmPigeon;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.BatchUpdateException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javax.swing.SwingWorker;

/**
 *
 * @author Алексей
 */
public class FindFiles extends SwingWorker<Boolean, String>{
    DcmPigeon frame;

    public FindFiles(DcmPigeon frame) {
        this.frame = frame;
    }
    
    @Override
    protected Boolean doInBackground() throws Exception {
        if(frame.reset){
            frame.jTextArea1.setText("");
            frame.readSettings();
            frame.opencvCheck();
            frame.reset=false;
        }
        Long fromDate=0L, toDate=0L;
        publish("Поиск файлов...");
        Thread.sleep(500);
        //получение даты последнего исследования
        if(frame.date1!=null){//если дата начала передана в параметре
            fromDate = frame.date1.getTime();
            frame.date1 = null;
            if(frame.date2!=null){//если вторая дата передана в параметре
                toDate = frame.date2.getTime();
                frame.date2 = null;
            }
        }else{//подключение к БД получение даты последнего исследования в мс
            try (Connection conn = DriverManager.getConnection(frame.dbUrl)){
                PreparedStatement stmt = conn.prepareStatement("SELECT max(files.modified) as lastmod FROM files;");
                ResultSet rs = stmt.executeQuery();
                if(rs.isBeforeFirst()){
                    rs.next();
                    if(rs.getLong("lastmod")>0){//если файлы в базе есть, то дата начала = дате последнего файла
                        fromDate = rs.getLong("lastmod");
                    }else{//если файлов в базе нет, то дата начала = текущая дата
                        if(frame.date1_mem==null)frame.date1_mem = new Date();
                        frame.date1 = frame.date1_mem;
                        fromDate = frame.date1.getTime();
                    }
                }
            } catch (SQLException ex) {
                publish("\nОшибка в запросе последнего файла:\n"+ex.getMessage());
            }
        }
        //поиск новых файлов для передачи
        final Long STARTPOINT = fromDate;//0L - !!!! отбирает все файлы
        final Long ENDPOINT = toDate;
        List<Path> files;
        try{
            if(ENDPOINT>0){
                files = Files.walk(Paths.get(frame.dcmPath))
                .filter(Files::isRegularFile)
                .filter(f->{
                    if(frame.dcmExt.length()>0){
                        return f.toString().toLowerCase().endsWith(frame.dcmExt);//только файлы с расширением
                    }else{
                        return !f.toString().toLowerCase().contains(".");//только файлы без расширения
                    }
                })
                .filter(f->f.toFile().lastModified()>STARTPOINT)
                .filter(f->f.toFile().lastModified()<=ENDPOINT)
                .collect(Collectors.toList());
            }else{
                files = Files.walk(Paths.get(frame.dcmPath))
                .filter(Files::isRegularFile)
                .filter(f->{
                    if(frame.dcmExt.length()>0){
                        return f.toString().toLowerCase().endsWith(frame.dcmExt);//только файлы с расширением
                    }else{
                        return !f.toString().toLowerCase().contains(".");//только файлы без расширения
                    }
                })
                .filter(f->f.toFile().lastModified()>STARTPOINT)
                .collect(Collectors.toList());
            }
            if(files.size()>0){//если файлы найдены, то добавляем их в базу
                //если файлы найдены, то производим добавление файлов в БД
                publish("\nНайдено " + files.size() + " файлов.\nДобавление файлов в базу данных...");
                Thread.sleep(500);
                SimpleDateFormat dateformat = new SimpleDateFormat("dd.MM.yyyy HH:mm:ss");
                //подключение к БД и добавление новых файлов в базу данных
                try (Connection conn = DriverManager.getConnection(frame.dbUrl)){
                    conn.setAutoCommit(false);
                    PreparedStatement stmt = conn.prepareStatement("INSERT OR IGNORE INTO files(date, name, modified) VALUES (?,?,?);");
                    files.forEach((Path file) -> {
                        try{
                            stmt.setString(1, dateformat.format(new Date()));
                            stmt.setString(2, file.toString());
                            stmt.setLong(3, file.toFile().lastModified());
                            stmt.addBatch(); 
                        }catch(SQLException ex){
                            publish("\nОшибка при формировании пакета:\n"+ ex.getMessage());
                        }    
                    });
                    try{
                        int r[] = stmt.executeBatch();
                        conn.commit();
                        int total = IntStream.of(r).sum();
                        publish("\nДобавлено "+ total + " файлов");
                    }catch(BatchUpdateException ex){
                        publish("\nОшибка при добавлении в БД:\n"+ ex.getMessage());
                        conn.rollback();
                        return false;
                    }
                    conn.setAutoCommit(true);
                }catch(SQLException ex) {
                    publish("\nОшибка подключении к БД для добавления файлов:\n"+ ex.getMessage());
                    return false;
                }
            }else{
                publish("\nНовых файлов не найдено.");
            }
        }catch(IOException ex){
            publish("\nОшибка при поиске файлов:\n"+ex.getMessage());
        }
        return true;
    }

    @Override
    protected void process(List<String> chunks) {
        chunks.forEach((String msg)->{
            frame.jTextArea1.append(msg);
        });
    }

    @Override
    protected void done() {
        Boolean status = false;
        try {
            status = get();
        } catch (InterruptedException | ExecutionException ex) {
            frame.jTextArea1.append("\n"+ ex.getMessage());
        }
        frame.jProgressBar1.setIndeterminate(false);
        if(status){
            SendFiles sendFiles = new SendFiles(frame);
            sendFiles.execute();
        }else{
            frame.jTextArea1.append("\n\nРабота прервана ошибкой");
        }
    }
}
