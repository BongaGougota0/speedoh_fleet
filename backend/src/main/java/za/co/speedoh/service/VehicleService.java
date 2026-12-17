package za.co.speedoh.service;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import za.co.speedoh.dto.CreateVehicleRequest;
import za.co.speedoh.dto.UpdateVehicleRequest;
import za.co.speedoh.dto.VehicleResponse;
import za.co.speedoh.entity.ModelHasRole;
import za.co.speedoh.entity.PackageType;
import za.co.speedoh.entity.User;
import za.co.speedoh.exceptions.DuplicateResourceException;
import za.co.speedoh.exceptions.ResourceNotFoundException;
import za.co.speedoh.mapper.VehicleMapper;
import za.co.speedoh.repository.CarModelRepository;
import za.co.speedoh.repository.PackageTypeRepository;
import za.co.speedoh.repository.RoleRepository;
import za.co.speedoh.repository.UserRepository;
import za.co.speedoh.repository.VehicleRepository;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

@Service
public class VehicleService {

    private static final String DRIVER_ROLE = "driver";
    private static final String GUARD_NAME = "web";
    private static final String DEFAULT_COLOR = "Black";

    private final VehicleRepository vehicleRepository;
    private final CarModelRepository carModelRepository;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PackageTypeRepository packageTypeRepository;

    public VehicleService(VehicleRepository vehicleRepository,
                          CarModelRepository carModelRepository,
                          UserRepository userRepository,
                          RoleRepository roleRepository,
                          PackageTypeRepository packageTypeRepository) {
        this.vehicleRepository = vehicleRepository;
        this.carModelRepository = carModelRepository;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.packageTypeRepository = packageTypeRepository;
    }

    @Transactional(readOnly = true)
    public List<VehicleResponse> findAll() {
        return vehicleRepository.findAllByOrderByIdAsc()
                .stream()
                .map(VehicleMapper::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public VehicleResponse findById(Long id) {
        return vehicleRepository.findDetailedById(id)
                .map(VehicleMapper::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Vehicle", id));
    }

    @Transactional
    public VehicleResponse create(CreateVehicleRequest request) {
        var carModel = carModelRepository.findById(request.carModelId())
                .orElseThrow(() -> new ResourceNotFoundException("Car model", request.carModelId()));
        var driver = resolveDriver(request.driverId());
        var packageType = resolvePackageType(request.packageTypeId()).orElse(null);
        var regNo = normalizeRegNo(request.regNo());
        if (vehicleRepository.existsByRegNo(regNo)) {
            throw new DuplicateResourceException("Vehicle registration number already exists: " + regNo);
        }

        var color = normalizeColor(request.color());
        var active = Objects.isNull(request.isActive()) ? true : request.isActive();
        var verified = Objects.nonNull(request.verified()) && request.verified();
        var vehicle = VehicleMapper.toEntity(regNo, color, active, verified, carModel, driver, packageType);
        try {
            var savedVehicle = vehicleRepository.saveAndFlush(vehicle);
            return VehicleMapper.toResponse(savedVehicle);
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateResourceException("Vehicle registration number already exists: " + regNo);
        }
    }

    @Transactional
    public VehicleResponse update(Long id, UpdateVehicleRequest request) {
        var vehicle = vehicleRepository.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Vehicle", id));
        var carModel = carModelRepository.findById(request.carModelId())
                .orElseThrow(() -> new ResourceNotFoundException("Car model", request.carModelId()));
        var driver = resolveDriver(request.driverId());
        var packageType = resolvePackageType(request.packageTypeId()).orElse(null);
        var regNo = normalizeRegNo(request.regNo());
        if (vehicleRepository.existsByRegNoAndIdNot(regNo, id)) {
            throw new DuplicateResourceException("Vehicle registration number already exists: " + regNo);
        }

        var color = normalizeColor(request.color());
        var active = Objects.isNull(request.isActive()) ? true : request.isActive();
        var verified = Objects.nonNull(request.verified()) && request.verified();
        VehicleMapper.applyUpdate(vehicle, regNo, color, active, verified, carModel, driver, packageType);
        try {
            vehicleRepository.saveAndFlush(vehicle);
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateResourceException("Vehicle registration number already exists: " + regNo);
        }

        return VehicleMapper.toResponse(vehicle);
    }

    private User resolveDriver(Long driverId) {
        var role = roleRepository.findByNameAndGuardName(DRIVER_ROLE, GUARD_NAME)
                .orElseThrow(() -> new IllegalStateException("Driver role is not configured"));
        return userRepository.findByIdAndRoleIdAndModelType(driverId, role.getId(), ModelHasRole.USER_MODEL_TYPE)
                .orElseThrow(() -> new ResourceNotFoundException("Driver", driverId));
    }

    private Optional<PackageType> resolvePackageType(Long packageTypeId) {
        if (Objects.isNull(packageTypeId)) {
            return Optional.empty();
        }
        return Optional.of(packageTypeRepository.findById(packageTypeId)
                .orElseThrow(() -> new ResourceNotFoundException("Package type", packageTypeId)));
    }

    private String normalizeRegNo(String regNo) {
        return regNo.trim().toUpperCase(Locale.ROOT);
    }

    private String normalizeColor(String color) {
        if (Objects.isNull(color)) {
            return DEFAULT_COLOR;
        }
        var trimmed = color.trim();
        return trimmed.isEmpty() ? DEFAULT_COLOR : trimmed;
    }
}
