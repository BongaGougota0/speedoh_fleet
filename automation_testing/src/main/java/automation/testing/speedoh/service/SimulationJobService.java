package automation.testing.speedoh.service;

import automation.testing.speedoh.dto.CreateSimulationJobRequest;
import automation.testing.speedoh.dto.PageResponse;
import automation.testing.speedoh.dto.QuartzJob;
import automation.testing.speedoh.dto.ReportResponse;
import automation.testing.speedoh.dto.SimulationJobResponse;
import automation.testing.speedoh.exceptions.DuplicateSimulationJobException;
import automation.testing.speedoh.exceptions.InvalidSimulationJobException;
import automation.testing.speedoh.exceptions.JobNotFoundException;
import automation.testing.speedoh.mapper.ReportMapper;
import automation.testing.speedoh.mapper.SimulationJobMapper;
import automation.testing.speedoh.models.AutomationTestingSpeedoh;
import automation.testing.speedoh.repository.IAutomationTestingSpeedoh;
import automation.testing.speedoh.repository.IReportRepository;
import automation.testing.speedoh.util.CronExpressionNormalizer;
import automation.testing.speedoh.util.SimulationStatus;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.text.ParseException;
import java.util.Objects;

@Service
public class SimulationJobService {

    private final IAutomationTestingSpeedoh jobRepository;
    private final IReportRepository reportRepository;
    private final SchedularService schedulerService;
    private final ScenarioClassResolver classResolver;

    public SimulationJobService(IAutomationTestingSpeedoh jobRepository,
                                IReportRepository reportRepository,
                                SchedularService schedulerService,
                                ScenarioClassResolver classResolver) {
        this.jobRepository = jobRepository;
        this.reportRepository = reportRepository;
        this.schedulerService = schedulerService;
        this.classResolver = classResolver;
    }

    @Transactional
    public SimulationJobResponse create(CreateSimulationJobRequest request) {
        var name = Objects.isNull(request.name()) ? "" : request.name().trim();
        if (name.isEmpty()) {
            throw new InvalidSimulationJobException("Job name must not be blank");
        }
        var normalizedExpression = validateCron(request.expression());
        classResolver.resolve(request.clazzJndi());

        if (jobRepository.existsByName(name)) {
            throw new DuplicateSimulationJobException("Job name already exists: " + name);
        }

        var job = SimulationJobMapper.toEntity(request);
        job.setName(name);
        job.setExpression(normalizedExpression);
        job.setStatus(SimulationStatus.READY);

        AutomationTestingSpeedoh saved;
        try {
            saved = jobRepository.saveAndFlush(job);
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateSimulationJobException("Job name already exists", ex);
        }

        var quartzJob = new QuartzJob(
                saved.getName(),
                saved.getExpression(),
                saved.getClazzJndi(),
                saved.getDescription()
        );
        schedulerService.schedule(quartzJob);
        registerRollbackCleanup(saved.getName());
        return SimulationJobMapper.toResponse(saved);
    }

    @Transactional(readOnly = true)
    public PageResponse<SimulationJobResponse> list(int page, int size) {
        var result = jobRepository.findAllByOrderByIdAsc(PageRequest.of(page, size));
        return new PageResponse<>(
                result.getContent()
                        .stream()
                        .map(SimulationJobMapper::toResponse)
                        .toList(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages(),
                result.isLast()
        );
    }

    @Transactional(readOnly = true)
    public SimulationJobResponse get(Long id) {
        return jobRepository.findById(id)
                .map(SimulationJobMapper::toResponse)
                .orElseThrow(JobNotFoundException::new);
    }

    @Transactional(readOnly = true)
    public PageResponse<ReportResponse> listReports(Long id, int page, int size) {
        var job = jobRepository.findById(id)
                .orElseThrow(JobNotFoundException::new);
        var result = reportRepository.findByNameOrderByCreatedDescIdDesc(
                job.getName(),
                PageRequest.of(page, size)
        );
        return new PageResponse<>(
                result.getContent()
                        .stream()
                        .map(ReportMapper::toResponse)
                        .toList(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages(),
                result.isLast()
        );
    }

    private String validateCron(String expression) {
        try {
            return CronExpressionNormalizer.normalize(expression);
        } catch (ParseException ex) {
            throw new InvalidSimulationJobException("Invalid Quartz cron expression: " + ex.getMessage());
        }
    }

    private void registerRollbackCleanup(String name) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != TransactionSynchronization.STATUS_COMMITTED) {
                    schedulerService.unscheduleQuietly(name);
                }
            }
        });
    }
}
