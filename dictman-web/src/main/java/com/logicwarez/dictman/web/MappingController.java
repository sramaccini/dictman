package com.logicwarez.dictman.web;

import java.net.URI;
import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.logicwarez.dictman.ImportMode;
import com.logicwarez.dictman.ImportResult;
import com.logicwarez.dictman.Mapping;
import com.logicwarez.dictman.MappingNotFoundException;
import com.logicwarez.dictman.NewMapping;
import com.logicwarez.dictman.web.DictmanApi.MappingRequest;
import com.logicwarez.dictman.web.DictmanApi.MappingTarget;
import com.logicwarez.dictman.web.DictmanApi.Reversed;
import com.logicwarez.dictman.web.DictmanApi.Translated;

/** Code translation under {@code dictman.web.mappings-path} (default {@code /api/v1/mappings}). */
@RestController
@RequestMapping("${dictman.web.mappings-path:/api/v1/mappings}")
public class MappingController {

    private final WebSupport web;

    public MappingController(WebSupport web) {
        this.web = web;
    }

    @GetMapping
    public List<Mapping> list(HttpServletRequest request) {
        return web.readerAdmin(request).mappings();
    }

    @GetMapping("/{mapping}")
    public ResponseEntity<Mapping> get(@PathVariable String mapping, HttpServletRequest request) {
        Mapping m = web.readerAdmin(request).mapping(mapping).orElseThrow(() -> new MappingNotFoundException(mapping));
        return ResponseEntity.ok().eTag(WebSupport.etag(m.version())).body(m);
    }

    @PostMapping
    public ResponseEntity<Mapping> create(@RequestBody MappingRequest body, HttpServletRequest request) {
        Mapping m = web.writer(request).createMapping(new NewMapping(body.code(), body.source(), body.target(),
                body.description()));
        return ResponseEntity.created(URI.create(request.getRequestURI() + "/" + m.code())).body(m);
    }

    @DeleteMapping("/{mapping}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String mapping, HttpServletRequest request) {
        web.writer(request).deleteMapping(mapping);
    }

    /** Pairs source → target: the merged view, or with {@code own=true} only the rows of the tenant. */
    @GetMapping("/{mapping}/entries")
    public Map<String, String> entries(@PathVariable String mapping,
                                       @RequestParam(defaultValue = "false") boolean own,
                                       HttpServletRequest request) {
        return own ? web.readerAdmin(request).ownMappingEntries(mapping)
                : web.reader(request).mappingSnapshot(mapping).pairs();
    }

    @GetMapping("/{mapping}/translate/{code}")
    public Translated translate(@PathVariable String mapping, @PathVariable String code, HttpServletRequest request) {
        String target = web.reader(request).translate(mapping, code)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No translation of " + code + " in " + mapping));
        return new Translated(code, target);
    }

    /** All the sources of a target: the caller decides what to do when there is more than one. */
    @GetMapping("/{mapping}/reverse/{code}")
    public Reversed reverse(@PathVariable String mapping, @PathVariable String code, HttpServletRequest request) {
        List<String> sources = web.reader(request).reverseAll(mapping, code);
        if (sources.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No source of " + code + " in " + mapping);
        }
        return new Reversed(code, sources);
    }

    @PutMapping("/{mapping}/entries/{source}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void put(@PathVariable String mapping, @PathVariable String source, @RequestBody MappingTarget body,
                    HttpServletRequest request) {
        web.writer(request).putMappingEntry(mapping, source, body.target());
    }

    @DeleteMapping("/{mapping}/entries/{source}")
    public ResponseEntity<Void> remove(@PathVariable String mapping, @PathVariable String source,
                                       HttpServletRequest request) {
        return web.writer(request).removeMappingEntry(mapping, source) ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    @PostMapping("/{mapping}/entries:import")
    public ImportResult importEntries(@PathVariable String mapping, @RequestBody Map<String, String> pairs,
                                      @RequestParam(defaultValue = "MERGE") ImportMode mode,
                                      HttpServletRequest request) {
        return web.writer(request).importMappingEntries(mapping, pairs, mode);
    }
}
