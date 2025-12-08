package com.catnib.poc.tm.domain;

import org.springframework.data.jpa.domain.Specification;

public final class TranslationMemorySpecifications {

    private TranslationMemorySpecifications() {
    }

    public static Specification<TranslationMemory> nameEquals(String name) {
        return (root, query, cb) -> cb.equal(root.get("name"), name);
    }
}
