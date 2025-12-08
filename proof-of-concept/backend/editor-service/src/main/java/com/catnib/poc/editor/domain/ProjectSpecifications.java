package com.catnib.poc.editor.domain;

import org.springframework.data.jpa.domain.Specification;

public final class ProjectSpecifications {

    private ProjectSpecifications() {
    }

    public static Specification<Project> nameEquals(String name) {
        return (root, query, cb) -> cb.equal(root.get("name"), name);
    }
}
