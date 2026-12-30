package com.example.library.dto;

import java.util.List;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;

public class BookRequest {
    @NotBlank private String title;
    @NotNull private String isbn;
    private int pages;
    private AuthorDto author;
    private List<String> tags;
}
