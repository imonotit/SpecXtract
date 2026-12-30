package com.example.library.model;

import com.example.library.dto.AuthorDto;

public class Book extends BaseEntity {
    private String title;
    private String isbn;
    private int pages;
    private AuthorDto author;
}
