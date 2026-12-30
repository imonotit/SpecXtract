package demo;

import org.springframework.web.bind.annotation.*;

public abstract class BaseController {

    // Fix: a handler inherited from a parent class
    @GetMapping("/health")
    public String health() {
        return "ok";
    }
}
