package kz.roadmonitor.web;

import jakarta.persistence.EntityNotFoundException;
import kz.roadmonitor.repository.PretrialClaimRepository;
import kz.roadmonitor.web.dto.ClaimDto;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Досудебные претензии — доступны юристам для просмотра и (в перспективе) подписания. */
@RestController
@RequestMapping("/api/claims")
@RequiredArgsConstructor
public class ClaimController {

    private final PretrialClaimRepository claimRepository;

    @GetMapping
    public List<ClaimDto> list() {
        return claimRepository.findAll().stream().map(ClaimDto::from).toList();
    }

    @GetMapping("/{id}")
    public ClaimDto get(@PathVariable Long id) {
        return claimRepository.findById(id)
                .map(ClaimDto::from)
                .orElseThrow(() -> new EntityNotFoundException("Претензия %d не найдена".formatted(id)));
    }
}
