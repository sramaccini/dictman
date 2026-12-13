package com.logicwarez.dictman.web;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.logicwarez.dictman.AmbiguousLabelException;
import com.logicwarez.dictman.AmbiguousMappingException;
import com.logicwarez.dictman.DictmanException;

/**
 * dictman exceptions as Problem Details (RFC 9457): not found → 404, conflicts (duplicates, versions, references,
 * ambiguities) → 409, invalid input → 400. Limited to the dictman controllers.
 */
@RestControllerAdvice(assignableTypes = {DictionaryController.class, MappingController.class})
public class DictmanExceptionHandler {

    private static final String TYPE = "https://github.com/sramaccini/dictman/problems/";

    @ExceptionHandler(DictmanException.class)
    public ProblemDetail dictman(DictmanException e) {
        HttpStatus status = switch (e.kind()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case INVALID -> HttpStatus.BAD_REQUEST;
        };
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, e.getMessage());
        String name = e.getClass().getSimpleName().replace("Exception", "");
        problem.setType(URI.create(TYPE + kebab(name)));
        problem.setTitle(name.replaceAll("([a-z])([A-Z])", "$1 $2"));
        if (e instanceof AmbiguousLabelException a) {
            problem.setProperty("codes", a.codes());
        } else if (e instanceof AmbiguousMappingException a) {
            problem.setProperty("sources", a.sources());
        }
        return problem;
    }

    private static String kebab(String camel) {
        return camel.replaceAll("([a-z])([A-Z])", "$1-$2").toLowerCase();
    }
}
