package automation.testing.speedoh.models;

import automation.testing.speedoh.dto.ImageReport;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "report")
@Getter
@Setter
public class Report {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(length = 36)
    private String id;

    @Column(nullable = false, length = 255)
    private String name;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(nullable = false, length = 64)
    private String status;

    @Column(nullable = false)
    private LocalDateTime created;

    private LocalDateTime completed;

    @Convert(converter = ImageReportListConverter.class)
    @Column(name = "screenshots", nullable = false, columnDefinition = "TEXT")
    private List<ImageReport> screenshots = new ArrayList<>();

}
