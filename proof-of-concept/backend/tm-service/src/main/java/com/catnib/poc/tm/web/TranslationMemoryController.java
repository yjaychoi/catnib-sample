package com.catnib.poc.tm.web;

import com.catnib.poc.tm.domain.TranslationMemory;
import com.catnib.poc.tm.domain.TranslationMemoryRepository;
import com.catnib.poc.tm.domain.TranslationMemorySpecifications;
import java.util.List;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/translation-memories")
class TranslationMemoryController {

    private final TranslationMemoryRepository repository;

    TranslationMemoryController(TranslationMemoryRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    List<TranslationMemory> list(@RequestParam(name = "name", required = false) String name) {
        Specification<TranslationMemory> spec = null;
        if (name != null && !name.isBlank()) {
            spec = Specification.where(TranslationMemorySpecifications.nameEquals(name));
        }
        return spec == null ? repository.findAll() : repository.findAll(spec);
    }

    @PostMapping
    TranslationMemory create(@RequestBody TranslationMemory tm) {
        return repository.save(tm);
    }
}
