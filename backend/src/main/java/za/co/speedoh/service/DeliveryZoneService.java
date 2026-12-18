package za.co.speedoh.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import za.co.speedoh.dto.DeliveryZoneResponse;
import za.co.speedoh.mapper.DeliveryZoneMapper;
import za.co.speedoh.repository.DeliveryZoneRepository;

import java.util.List;

@Service
public class DeliveryZoneService {

    private final DeliveryZoneRepository deliveryZoneRepository;

    public DeliveryZoneService(DeliveryZoneRepository deliveryZoneRepository) {
        this.deliveryZoneRepository = deliveryZoneRepository;
    }

    @Transactional(readOnly = true)
    public List<DeliveryZoneResponse> findAllActive() {
        return deliveryZoneRepository.findByActiveTrueOrderByNameAscIdAsc()
                .stream()
                .map(DeliveryZoneMapper::toResponse)
                .toList();
    }
}
