package za.co.speedoh.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import za.co.speedoh.dto.DriverLocationRequest;
import za.co.speedoh.dto.DriverLocationResponse;
import za.co.speedoh.service.DriverLocationService;

@RestController
@RequestMapping("/api/driver/location")
public class DriverLocationController {

    private final DriverLocationService driverLocationService;

    public DriverLocationController(DriverLocationService driverLocationService) {
        this.driverLocationService = driverLocationService;
    }

    @PutMapping
    public DriverLocationResponse update(@AuthenticationPrincipal Jwt jwt,
                                         @Valid @RequestBody DriverLocationRequest request) {
        return driverLocationService.update(
                Long.valueOf(jwt.getSubject()),
                request
        );
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt) {
        driverLocationService.delete(Long.valueOf(jwt.getSubject()));
    }
}
