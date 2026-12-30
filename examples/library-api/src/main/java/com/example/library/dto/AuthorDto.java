package com.example.library.dto;

import javax.validation.constraints.NotBlank;

public class AuthorDto {
    @NotBlank private String name;
    private String country;
}
