package za.co.speedoh.mapper;

import za.co.speedoh.dto.PackageTypeResponse;
import za.co.speedoh.entity.PackageType;

public final class PackageTypeMapper {

    private PackageTypeMapper() {
    }

    public static PackageTypeResponse toResponse(PackageType packageType) {
        return new PackageTypeResponse(
                packageType.getId(),
                packageType.getName()
        );
    }
}
