package demo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.web.bind.annotation.*;

// Fix: constants in paths.  The path is ApiPaths.ORDERS = "/api" + "/orders"
@RestController
@RequestMapping(ApiPaths.ORDERS)
public class OrderController {

    @GetMapping(ApiPaths.BY_ID)
    public Order get(@PathVariable Long id) {
        return null;
    }

    // Fix: @JsonProperty renames a field, @JsonIgnore removes it
    @PostMapping
    public Order create(@RequestBody OrderRequest request) {
        return null;
    }
}

class OrderRequest {
    @JsonProperty("customer_id") private Long customerId;
    private int quantity;
    @JsonIgnore private String internalNote;
}

class Order {
    private Long id;
    private int quantity;
}
