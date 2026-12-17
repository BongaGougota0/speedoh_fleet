package za.co.speedoh.service;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import za.co.speedoh.dto.CreateDriverRequest;
import za.co.speedoh.dto.DriverResponse;
import za.co.speedoh.dto.UpdateDriverRequest;
import za.co.speedoh.entity.ModelHasRole;
import za.co.speedoh.entity.Role;
import za.co.speedoh.entity.User;
import za.co.speedoh.exceptions.DuplicateResourceException;
import za.co.speedoh.exceptions.ResourceNotFoundException;
import za.co.speedoh.mapper.DriverMapper;
import za.co.speedoh.repository.ModelHasRoleRepository;
import za.co.speedoh.repository.RoleRepository;
import za.co.speedoh.repository.UserRepository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
public class DriverService {

    private static final String DRIVER_ROLE = "driver";
    private static final String GUARD_NAME = "web";
    private static final String DEFAULT_LANGUAGE = "en";

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final ModelHasRoleRepository modelHasRoleRepository;
    private final PasswordEncoder passwordEncoder;

    public DriverService(UserRepository userRepository,
                         RoleRepository roleRepository,
                         ModelHasRoleRepository modelHasRoleRepository,
                         PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.modelHasRoleRepository = modelHasRoleRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public List<DriverResponse> findAll() {
        var role = driverRole();
        return userRepository.findAllByRoleIdAndModelType(role.getId(), ModelHasRole.USER_MODEL_TYPE)
                .stream()
                .map(DriverMapper::toResponse)
                .toList();
    }

    public DriverResponse findById(Long id) {
        var role = driverRole();
        return userRepository.findByIdAndRoleIdAndModelType(id, role.getId(), ModelHasRole.USER_MODEL_TYPE)
                .map(DriverMapper::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Driver", id));
    }

    @Transactional
    public DriverResponse create(CreateDriverRequest request) {
        var name = request.name().trim();
        var email = request.email().trim();
        var phone = request.phone().trim();
        var code = trimToNull(request.code()).orElse(null);
        var countryCode = trimToNull(request.countryCode()).orElse(null);
        var language = trimToNull(request.language()).orElse(DEFAULT_LANGUAGE);
        var commission = Objects.isNull(request.commission()) ? BigDecimal.ZERO : request.commission();

        if (userRepository.existsByEmail(email)) {
            throw new DuplicateResourceException("Email already exists: " + email);
        }
        if (userRepository.existsByPhone(phone)) {
            throw new DuplicateResourceException("Phone already exists: " + phone);
        }
        if (Objects.nonNull(code) && userRepository.existsByCode(code)) {
            throw new DuplicateResourceException("Code already exists: " + code);
        }

        var role = driverRole();
        var encodedPassword = passwordEncoder.encode(request.password());
        var user = DriverMapper.toEntity(name, email, phone, code, countryCode, language, commission, encodedPassword);
        User savedUser;
        try {
            savedUser = userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateResourceException("A user with the same email, phone, or code already exists");
        }

        var modelHasRole = new ModelHasRole();
        modelHasRole.setRoleId(role.getId());
        modelHasRole.setModelId(savedUser.getId());
        modelHasRole.setModelType(ModelHasRole.USER_MODEL_TYPE);
        modelHasRoleRepository.saveAndFlush(modelHasRole);

        return DriverMapper.toResponse(savedUser);
    }

    @Transactional
    public DriverResponse update(Long id, UpdateDriverRequest request) {
        var role = driverRole();
        var user = userRepository.findByIdAndRoleIdAndModelType(id, role.getId(), ModelHasRole.USER_MODEL_TYPE)
                .orElseThrow(() -> new ResourceNotFoundException("Driver", id));

        var name = request.name().trim();
        var email = request.email().trim();
        var phone = request.phone().trim();
        var code = trimToNull(request.code()).orElse(null);
        var countryCode = trimToNull(request.countryCode()).orElse(null);
        var language = trimToNull(request.language()).orElse(DEFAULT_LANGUAGE);
        var commission = Objects.isNull(request.commission()) ? BigDecimal.ZERO : request.commission();
        var active = Objects.isNull(request.isActive()) ? true : request.isActive();

        if (userRepository.existsByEmailAndIdNot(email, id)) {
            throw new DuplicateResourceException("Email already exists: " + email);
        }
        if (userRepository.existsByPhoneAndIdNot(phone, id)) {
            throw new DuplicateResourceException("Phone already exists: " + phone);
        }
        if (Objects.nonNull(code) && userRepository.existsByCodeAndIdNot(code, id)) {
            throw new DuplicateResourceException("Code already exists: " + code);
        }

        DriverMapper.applyUpdate(user, name, email, phone, code, countryCode, language, commission, active);
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateResourceException("A user with the same email, phone, or code already exists");
        }

        return DriverMapper.toResponse(user);
    }

    private Role driverRole() {
        return roleRepository.findByNameAndGuardName(DRIVER_ROLE, GUARD_NAME)
                .orElseThrow(() -> new IllegalStateException("Driver role is not configured"));
    }

    private Optional<String> trimToNull(String value) {
        return Optional.ofNullable(value)
                .map(String::trim)
                .filter(trimmed -> !trimmed.isEmpty());
    }
}
