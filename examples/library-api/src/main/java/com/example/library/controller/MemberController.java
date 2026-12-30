package com.example.library.controller;

import com.example.library.dto.MemberRequest;
import com.example.library.model.Member;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/members")
public class MemberController {

    @GetMapping
    public List<Member> list(@RequestHeader("X-Tenant") String tenant) {
        return null;
    }

    @PostMapping
    public Member register(@RequestBody MemberRequest request) {
        return null;
    }

    @GetMapping("/{id}/loans")
    public List<String> loans(@PathVariable Long id) {
        return null;
    }
}
