package za.co.speedoh.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import za.co.speedoh.dto.PackageTypeResponse;
import za.co.speedoh.mapper.PackageTypeMapper;
import za.co.speedoh.repository.PackageTypeRepository;

import java.util.List;

@Service
public class PackageTypeService {

    private final PackageTypeRepository packageTypeRepository;

    public PackageTypeService(PackageTypeRepository packageTypeRepository) {
        this.packageTypeRepository = packageTypeRepository;
    }

    @Transactional(readOnly = true)
    public List<PackageTypeResponse> findAll() {
        return packageTypeRepository.findAllActiveOrdered()
                .stream()
                .map(PackageTypeMapper::toResponse)
                .toList();
    }
}
