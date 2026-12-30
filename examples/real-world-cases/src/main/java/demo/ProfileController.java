package demo;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/profile")
public class ProfileController {

    // Fix: @AuthenticationPrincipal is filled in by the server (not an input), @CookieValue is an input
    @GetMapping
    public String show(@AuthenticationPrincipal User user, @CookieValue("session") String session) {
        return null;
    }
}

class User {
    private String name;
}
