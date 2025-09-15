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
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javax.swing.SwingWorker;

/**
 * Класс для поиска и добавления DICOM файлов в базу данных
 * @author Алексей
 */
public class FindFiles extends SwingWorker<Boolean, String> {
    private static final Logger LOGGER = Logger.getLogger(FindFiles.class.getName());
    
    private final DcmPigeon frame;
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("dd.MM.yyyy HH:mm:ss");

    public FindFiles(DcmPigeon frame) {
        this.frame = frame;
    }
    
    @Override
    protected Boolean doInBackground() {
        try {
            initializeFrame();
            Long[] dateRange = getDateRange();
            List<Path> files = findFiles(dateRange[0], dateRange[1]);
            
            return processFoundFiles(files);
            
        } catch (IOException | InterruptedException ex) {
            publish("\nКритическая ошибка: " + ex.getMessage());
            LOGGER.log(Level.SEVERE, "Ошибка в doInBackground", ex);
            return false;
        }
    }

    private void initializeFrame() throws InterruptedException {
        if (frame.reset) {
            frame.jTextArea1.setText("");
            frame.readSettings();
            frame.opencvCheck();
            frame.reset = false;
        }
        publish("Поиск файлов...");
        Thread.sleep(500);
    }

    private Long[] getDateRange() {
        Long fromDate = 0L;
        Long toDate = Long.MAX_VALUE;

        // Обработка переданных дат
        if (frame.date1 != null) {
            fromDate = frame.date1.getTime();
            frame.date1 = null;
            if (frame.date2 != null) {
                toDate = frame.date2.getTime();
                frame.date2 = null;
            }
        } else {
            // Получение даты из базы данных
            fromDate = getLastModifiedDateFromDatabase();
        }

        return new Long[]{fromDate, toDate};
    }

    private Long getLastModifiedDateFromDatabase() {
        Long lastModified = 0L;
        
        try (Connection conn = DriverManager.getConnection(frame.dbUrl);
             PreparedStatement stmt = conn.prepareStatement(
                 "SELECT MAX(files.modified) as lastmod FROM files")) {
            
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    lastModified = rs.getLong("lastmod");
                    if (rs.wasNull() || lastModified <= 0) {
                        if (frame.date1_mem == null) {
                            frame.date1_mem = new Date();
                        }
                        lastModified = frame.date1_mem.getTime();
                    }
                }
            }
        } catch (SQLException ex) {
            publish("\nОшибка в запросе последнего файла:\n" + ex.getMessage());
            LOGGER.log(Level.WARNING, "Ошибка получения даты из БД", ex);
        }
        
        return lastModified;
    }

    private List<Path> findFiles(Long startDate, Long endDate) throws IOException {
        Path searchPath = Paths.get(frame.dcmPath);
        
        if (!Files.exists(searchPath) || !Files.isDirectory(searchPath)) {
            throw new IOException("Путь не существует или не является директорией: " + frame.dcmPath);
        }

        return Files.walk(searchPath)
                .filter(Files::isRegularFile)
                .filter(this::isValidFileExtension)
                .filter(file -> isFileInDateRange(file, startDate, endDate))
                .collect(Collectors.toList());
    }

    private boolean isValidFileExtension(Path file) {
        String fileName = file.toString().toLowerCase();
        
        if (frame.dcmExt != null && !frame.dcmExt.trim().isEmpty()) {
            return fileName.endsWith(frame.dcmExt.toLowerCase());
        } else {
            return !fileName.contains(".");
        }
    }

    private boolean isFileInDateRange(Path file, Long startDate, Long endDate) {
        try {
            long fileModified = Files.getLastModifiedTime(file).toMillis();
            return fileModified > startDate && fileModified <= endDate;
        } catch (IOException ex) {
            publish("\nОшибка получения времени файла: " + file.toString());
            return false;
        }
    }

    private Boolean processFoundFiles(List<Path> files) {
        if (files.isEmpty()) {
            publish("\nНовых файлов не найдено.");
            return true;
        }

        publish("\nНайдено " + files.size() + " файлов.\nДобавление файлов в базу данных...");
        
        try {
            Thread.sleep(500);
            return addFilesToDatabase(files);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            publish("\nОперация прервана");
            return false;
        }
    }

    private Boolean addFilesToDatabase(List<Path> files) {
        String sql = "INSERT OR IGNORE INTO files(date, name, modified) VALUES (?,?,?)";
        
        try (Connection conn = DriverManager.getConnection(frame.dbUrl);
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            
            conn.setAutoCommit(false);
            
            for (Path file : files) {
                try {
                    stmt.setString(1, dateFormat.format(new Date()));
                    stmt.setString(2, file.toString());
                    stmt.setLong(3, Files.getLastModifiedTime(file).toMillis());
                    stmt.addBatch();
                } catch (IOException ex) {
                    publish("\nОшибка обработки файла: " + file.toString());
                }
            }
            
            int[] results = stmt.executeBatch();
            conn.commit();
            
            int successCount = IntStream.of(results).sum();
            publish("\nДобавлено " + successCount + " файлов из " + files.size());
            
            return successCount > 0;
            
        } catch (BatchUpdateException ex) {
            publish("\nОшибка при добавлении в БД:\n" + ex.getMessage());
            LOGGER.log(Level.SEVERE, "Batch update error", ex);
            return false;
        } catch (SQLException ex) {
            publish("\nОшибка подключения к БД:\n" + ex.getMessage());
            LOGGER.log(Level.SEVERE, "Database connection error", ex);
            return false;
        }
    }

    @Override
    protected void process(List<String> chunks) {
        chunks.forEach(frame.jTextArea1::append);
    }

    @Override
    protected void done() {
        frame.jProgressBar1.setIndeterminate(false);
        
        try {
            Boolean status = get();
            if (status) {
                new SendFiles(frame).execute();
            } else {
                frame.jTextArea1.append("\n\nРабота прервана ошибкой");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            frame.jTextArea1.append("\nОперация прервана");
        } catch (ExecutionException ex) {
            frame.jTextArea1.append("\nОшибка выполнения: " + ex.getMessage());
            LOGGER.log(Level.SEVERE, "Execution error", ex);
        }
    }
}
