package za.co.speedoh.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import za.co.speedoh.dto.ClientOrderDetailResponse;
import za.co.speedoh.dto.ClientOrderResponse;
import za.co.speedoh.dto.CreateClientOrderRequest;
import za.co.speedoh.service.ClientOrderService;

import java.util.List;

@RestController
@RequestMapping("/api/client/orders")
public class ClientOrderController {

    private final ClientOrderService clientOrderService;

    public ClientOrderController(ClientOrderService clientOrderService) {
        this.clientOrderService = clientOrderService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ClientOrderDetailResponse create(@AuthenticationPrincipal Jwt jwt,
                                            @Valid @RequestPart("order") CreateClientOrderRequest request,
                                            @RequestPart(value = "images", required = false)
                                            List<MultipartFile> images) {
        return clientOrderService.create(
                Long.valueOf(jwt.getSubject()),
                request,
                images
        );
    }

    @GetMapping
    public List<ClientOrderResponse> findHistory(@AuthenticationPrincipal Jwt jwt) {
        return clientOrderService.findHistory(Long.valueOf(jwt.getSubject()));
    }

    @GetMapping("/{id}")
    public ClientOrderDetailResponse findOrder(@AuthenticationPrincipal Jwt jwt,
                                              @PathVariable Long id) {
        return clientOrderService.findOrder(
                Long.valueOf(jwt.getSubject()),
                id
        );
    }
}
