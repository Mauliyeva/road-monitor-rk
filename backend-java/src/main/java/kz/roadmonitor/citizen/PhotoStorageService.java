package kz.roadmonitor.citizen;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

/** Сохраняет фото, прикреплённые гражданами, на локальный диск (вместо внешнего S3 — для простоты пилота). */
@Slf4j
@Service
public class PhotoStorageService {

    private final Path uploadDir;

    public PhotoStorageService(@Value("${roadmonitor.upload-dir:./uploads}") String uploadDirProperty) throws IOException {
        this.uploadDir = Path.of(uploadDirProperty).toAbsolutePath().normalize();
        Files.createDirectories(uploadDir);
    }

    /** Сохраняет файл и возвращает относительный путь (для хранения в БД и последующей раздачи). */
    public String store(MultipartFile file) {
        if (file == null || file.isEmpty()) return null;
        String ext = StringUtils.getFilenameExtension(file.getOriginalFilename());
        String name = UUID.randomUUID() + (ext != null ? "." + ext : "");
        Path target = uploadDir.resolve(name);
        try {
            Files.copy(file.getInputStream(), target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.error("Не удалось сохранить фото {}: {}", file.getOriginalFilename(), e.getMessage());
            return null;
        }
        return name;
    }

    public Path resolve(String storedName) {
        return uploadDir.resolve(storedName).normalize();
    }
}
