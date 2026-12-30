package demo;

import org.springframework.web.bind.annotation.*;

@RestController
public class ReportController implements ReportsApi {

    @Override
    public Report get(int year) {
        return null;
    }
}
