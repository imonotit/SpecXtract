package demo;

import org.springframework.web.bind.annotation.*;

// Fix: a controller whose endpoints cannot be found gets a warning (GeneratedApi is not in the project)
@RestController
public class LegacyController implements GeneratedApi {
}
