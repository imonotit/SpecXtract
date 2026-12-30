package demo;

import org.springframework.web.bind.annotation.*;

// Fix: the mappings are on an interface, the controller only implements it
@RequestMapping("/api/reports")
public interface ReportsApi {

    @GetMapping("/{year}")
    Report get(@PathVariable int year);
}

class Report {
    private int year;
    private String summary;
}
