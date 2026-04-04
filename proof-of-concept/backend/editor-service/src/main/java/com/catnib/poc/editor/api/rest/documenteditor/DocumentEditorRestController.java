package com.catnib.poc.editor.api.rest.documenteditor;

import io.swagger.v3.oas.annotations.tags.Tag;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@RestController
@RequestMapping(path = "/api/projects/{projectId}/documents/{documentId}/editor", version = "1.0+")
@Tag(name = "Document Editor", description = "Document editor bootstrap endpoints")
public @interface DocumentEditorRestController {}
