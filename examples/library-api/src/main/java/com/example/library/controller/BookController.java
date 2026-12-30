package com.example.library.controller;

import com.example.library.dto.BookRequest;
import com.example.library.model.Book;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/books")
public class BookController {

    @GetMapping
    public List<Book> list(@RequestParam(required = false) String author,
                           @RequestParam(defaultValue = "0") int page) {
        return null;
    }

    @GetMapping("/{id}")
    public Book get(@PathVariable Long id) {
        return null;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Book create(@RequestBody BookRequest request) {
        return null;
    }

    @PutMapping("/{id}")
    public ResponseEntity<Book> update(@PathVariable("id") Long bookId, @RequestBody BookRequest request) {
        return null;
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
    }
}
