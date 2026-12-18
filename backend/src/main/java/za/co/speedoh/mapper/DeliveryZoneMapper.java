package za.co.speedoh.mapper;

import za.co.speedoh.dto.DeliveryZoneResponse;
import za.co.speedoh.entity.DeliveryZone;

public final class DeliveryZoneMapper {

    private DeliveryZoneMapper() {
    }

    public static DeliveryZoneResponse toResponse(DeliveryZone deliveryZone) {
        return new DeliveryZoneResponse(
                deliveryZone.getId(),
                deliveryZone.getName()
        );
    }
}
