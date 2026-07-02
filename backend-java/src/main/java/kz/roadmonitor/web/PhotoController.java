package kz.roadmonitor.web;

import kz.roadmonitor.citizen.PhotoStorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.nio.file.Path;

/** Раздача локально сохранённых фото гражданских обращений. */
@RestController
@RequiredArgsConstructor
public class PhotoController {

    private final PhotoStorageService photoStorageService;

    @GetMapping("/api/photos/{name}")
    public ResponseEntity<Resource> get(@PathVariable String name) {
        Path path = photoStorageService.resolve(name);
        if (!Files.exists(path)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(new FileSystemResource(path));
    }
}
