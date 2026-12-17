package za.co.speedoh.mapper;

import za.co.speedoh.dto.DriverResponse;
import za.co.speedoh.entity.User;

import java.math.BigDecimal;
import java.util.Objects;

public final class DriverMapper {

    private DriverMapper() {
    }

    public static DriverResponse toResponse(User user) {
        var commission = Objects.isNull(user.getCommission()) ? BigDecimal.ZERO : user.getCommission();
        return new DriverResponse(
                user.getId(),
                user.getCode(),
                user.getName(),
                user.getEmail(),
                user.getPhone(),
                user.getCountryCode(),
                commission,
                user.isActive(),
                user.isOnline(),
                user.getLanguage(),
                user.getCreatedAt(),
                user.getUpdatedAt()
        );
    }

    public static User toEntity(String name,
                                String email,
                                String phone,
                                String code,
                                String countryCode,
                                String language,
                                BigDecimal commission,
                                String encodedPassword) {
        var user = new User();
        user.setName(name);
        user.setEmail(email);
        user.setPhone(phone);
        user.setCode(code);
        user.setCountryCode(countryCode);
        user.setLanguage(language);
        user.setCommission(commission);
        user.setPassword(encodedPassword);
        user.setActive(true);
        user.setOnline(false);
        return user;
    }

    public static void applyUpdate(User user,
                                   String name,
                                   String email,
                                   String phone,
                                   String code,
                                   String countryCode,
                                   String language,
                                   BigDecimal commission,
                                   boolean active) {
        user.setName(name);
        user.setEmail(email);
        user.setPhone(phone);
        user.setCode(code);
        user.setCountryCode(countryCode);
        user.setLanguage(language);
        user.setCommission(commission);
        user.setActive(active);
    }
}
