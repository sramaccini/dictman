package com.logicwarez.dictman.web;

import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.logicwarez.dictman.Dictionary;
import com.logicwarez.dictman.DictionaryNotFoundException;
import com.logicwarez.dictman.DictionaryUpdate;
import com.logicwarez.dictman.Entry;
import com.logicwarez.dictman.EntryFilter;
import com.logicwarez.dictman.EntryNotFoundException;
import com.logicwarez.dictman.ImportMode;
import com.logicwarez.dictman.ImportResult;
import com.logicwarez.dictman.NewDictionary;
import com.logicwarez.dictman.web.DictmanApi.Decoded;
import com.logicwarez.dictman.web.DictmanApi.DictionaryRequest;
import com.logicwarez.dictman.web.DictmanApi.Encoded;
import com.logicwarez.dictman.web.DictmanApi.EntryRequest;
import com.logicwarez.dictman.web.DictmanApi.EntryView;

/**
 * Dictionaries and their entries under {@code dictman.web.base-path} (default {@code /api/v1/dictionaries}).
 * Reads use the merged view of the tenant; {@code own=true} lists only the rows of the tenant (or the global rows).
 */
@RestController
@RequestMapping("${dictman.web.base-path:/api/v1/dictionaries}")
public class DictionaryController {

    private final WebSupport web;

    public DictionaryController(WebSupport web) {
        this.web = web;
    }

    // --- Definitions ---

    @GetMapping
    public List<Dictionary> list(HttpServletRequest request) {
        return web.readerAdmin(request).dictionaries();
    }

    @GetMapping("/{dictionary}")
    public ResponseEntity<Dictionary> get(@PathVariable String dictionary, HttpServletRequest request) {
        Dictionary d = web.readerAdmin(request).dictionary(dictionary)
                .orElseThrow(() -> new DictionaryNotFoundException(dictionary));
        return ResponseEntity.ok().eTag(WebSupport.etag(d.version())).body(d);
    }

    @PostMapping
    public ResponseEntity<Dictionary> create(@RequestBody DictionaryRequest body, HttpServletRequest request) {
        Dictionary d = web.writer(request).create(new NewDictionary(body.code(), body.name(), body.description(),
                body.parentDictionary()));
        return ResponseEntity.created(URI.create(request.getRequestURI() + "/" + d.code()))
                .eTag(WebSupport.etag(d.version())).body(d);
    }

    @PutMapping("/{dictionary}")
    public ResponseEntity<Dictionary> update(@PathVariable String dictionary, @RequestBody DictionaryRequest body,
                                             @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                             HttpServletRequest request) {
        Dictionary d = web.writer(request).update(dictionary, new DictionaryUpdate(body.name(), body.description(),
                body.parentDictionary()), WebSupport.expectedVersion(ifMatch));
        return ResponseEntity.ok().eTag(WebSupport.etag(d.version())).body(d);
    }

    @DeleteMapping("/{dictionary}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String dictionary, HttpServletRequest request) {
        web.writer(request).delete(dictionary);
    }

    // --- Reads ---

    @GetMapping("/{dictionary}/entries")
    public List<EntryView> entries(@PathVariable String dictionary,
                                   @RequestParam(defaultValue = "false") boolean includeInactive,
                                   @RequestParam(defaultValue = "false") boolean anyValidity,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                   LocalDate at,
                                   @RequestParam(required = false) String parent,
                                   @RequestParam(defaultValue = "false") boolean own,
                                   HttpServletRequest request) {
        if (own) {
            return EntryView.of(web.readerAdmin(request).ownEntries(dictionary));
        }
        return EntryView.of(web.reader(request).entries(dictionary,
                new EntryFilter(includeInactive, anyValidity, at, parent)));
    }

    @GetMapping("/{dictionary}/entries/{code}")
    public ResponseEntity<EntryView> entry(@PathVariable String dictionary, @PathVariable String code,
                                           HttpServletRequest request) {
        Entry e = web.reader(request).entry(dictionary, code)
                .orElseThrow(() -> new EntryNotFoundException(dictionary, code));
        return ResponseEntity.ok().eTag(WebSupport.etag(e.version())).body(EntryView.of(e));
    }

    /** Children in the same dictionary, or in {@code dictionary} when given (e.g. the provinces of a region). */
    @GetMapping("/{dictionary}/entries/{code}/children")
    public List<EntryView> children(@PathVariable String dictionary, @PathVariable String code,
                                    @RequestParam(name = "dictionary", required = false) String childDictionary,
                                    HttpServletRequest request) {
        var reader = web.reader(request);
        return EntryView.of(childDictionary == null ? reader.children(dictionary, code)
                : reader.children(dictionary, code, childDictionary));
    }

    @GetMapping("/{dictionary}/entries/{code}/ancestors")
    public List<EntryView> ancestors(@PathVariable String dictionary, @PathVariable String code,
                                     HttpServletRequest request) {
        return EntryView.of(web.reader(request).ancestors(dictionary, code));
    }

    @GetMapping("/{dictionary}/decode/{code}")
    public Decoded decode(@PathVariable String dictionary, @PathVariable String code,
                          @RequestParam(required = false) String lang, HttpServletRequest request) {
        String label = web.reader(request).decode(dictionary, code, locale(lang))
                .orElseThrow(() -> new EntryNotFoundException(dictionary, code));
        return new Decoded(code, label);
    }

    @GetMapping("/{dictionary}/encode")
    public Encoded encode(@PathVariable String dictionary, @RequestParam String label,
                          @RequestParam(required = false) String lang, HttpServletRequest request) {
        String code = web.reader(request).encode(dictionary, label, locale(lang))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No entry of " + dictionary + " has that label"));
        return new Encoded(label, code);
    }

    private static Locale locale(String lang) {
        return lang == null || lang.isBlank() ? null : Locale.forLanguageTag(lang);
    }

    // --- Writes ---

    @PostMapping("/{dictionary}/entries")
    public ResponseEntity<EntryView> addEntry(@PathVariable String dictionary, @RequestBody EntryRequest body,
                                              HttpServletRequest request) {
        Entry e = web.writer(request).addEntry(dictionary, body.toNewEntry());
        return ResponseEntity.created(URI.create(request.getRequestURI() + "/" + e.code()))
                .eTag(WebSupport.etag(e.version())).body(EntryView.of(e));
    }

    @PutMapping("/{dictionary}/entries/{code}")
    public ResponseEntity<EntryView> updateEntry(@PathVariable String dictionary, @PathVariable String code,
                                                 @RequestBody EntryRequest body,
                                                 @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                                 HttpServletRequest request) {
        Entry e = web.writer(request).updateEntry(dictionary, code, body.values(),
                WebSupport.expectedVersion(ifMatch));
        return ResponseEntity.ok().eTag(WebSupport.etag(e.version())).body(EntryView.of(e));
    }

    @DeleteMapping("/{dictionary}/entries/{code}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteEntry(@PathVariable String dictionary, @PathVariable String code, HttpServletRequest request) {
        web.writer(request).deleteEntry(dictionary, code);
    }

    @PostMapping("/{dictionary}/entries:import")
    public ImportResult importEntries(@PathVariable String dictionary, @RequestBody List<EntryRequest> body,
                                      @RequestParam(defaultValue = "MERGE") ImportMode mode,
                                      HttpServletRequest request) {
        return web.writer(request).importEntries(dictionary, body.stream().map(EntryRequest::toNewEntry).toList(),
                mode);
    }
}
