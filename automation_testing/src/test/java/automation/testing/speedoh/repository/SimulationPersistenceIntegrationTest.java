package automation.testing.speedoh.repository;

import automation.testing.speedoh.dto.ImageReport;
import automation.testing.speedoh.models.AutomationTestingSpeedoh;
import automation.testing.speedoh.models.Report;
import automation.testing.speedoh.util.SimulationStatus;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestConstructor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class SimulationPersistenceIntegrationTest {

    private final IAutomationTestingSpeedoh jobRepository;
    private final IReportRepository reportRepository;
    private final JdbcTemplate jdbcTemplate;
    private final PlatformTransactionManager transactionManager;

    SimulationPersistenceIntegrationTest(IAutomationTestingSpeedoh jobRepository,
                                         IReportRepository reportRepository,
                                         JdbcTemplate jdbcTemplate,
                                         PlatformTransactionManager transactionManager) {
        this.jobRepository = jobRepository;
        this.reportRepository = reportRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.transactionManager = transactionManager;
    }

    @Test
    void liquibaseTablesExist() {
        var count = jdbcTemplate.queryForObject(
                """
                select count(*)
                  from information_schema.tables
                 where table_schema = 'public'
                   and table_name in ('automation_testing_speedoh', 'report')
                """,
                Integer.class);

        assertEquals(2, count);
    }

    @Test
    void savesReadsUpdatesAndPaginatesJobs() {
        var suffix = suffix();
        var first = job("persist-first-" + suffix, "PersistClazzA" + suffix);
        var second = job("persist-second-" + suffix, "PersistClazzB" + suffix);
        var third = job("persist-third-" + suffix, "PersistClazzC" + suffix);
        var savedFirst = jobRepository.saveAndFlush(first);
        var savedSecond = jobRepository.saveAndFlush(second);
        var savedThird = jobRepository.saveAndFlush(third);

        assertNotNull(savedFirst.getId());
        assertTrue(savedFirst.getId() < savedSecond.getId());
        assertTrue(savedSecond.getId() < savedThird.getId());
        assertTrue(jobRepository.existsByName(first.getName()));
        assertTrue(jobRepository.existsByClazzJndi(first.getClazzJndi()));
        assertFalse(jobRepository.existsByName("does-not-exist-" + suffix));
        var byName = jobRepository.findByName(first.getName()).orElseThrow();
        assertEquals(first.getDescription(), byName.getDescription());
        assertEquals(SimulationStatus.READY, byName.getStatus());
        assertTrue(jobRepository.findByClazzJndi(first.getClazzJndi()).isPresent());
        assertTrue(jobRepository.findByClazzJndiAndStatus(
                first.getClazzJndi(), SimulationStatus.READY).isPresent());

        var createdIds = List.of(savedFirst.getId(), savedSecond.getId(), savedThird.getId());
        var page = jobRepository.findAllByOrderByIdAsc(PageRequest.of(0, 100));
        var orderedIds = page.getContent()
                .stream()
                .map(AutomationTestingSpeedoh::getId)
                .toList();
        assertEquals(orderedIds.stream().sorted().toList(), orderedIds);
        assertTrue(orderedIds.containsAll(createdIds));

        var firstPage = jobRepository.findAllByOrderByIdAsc(PageRequest.of(0, 2));
        assertEquals(0, firstPage.getNumber());
        assertEquals(2, firstPage.getSize());
        assertEquals(2, firstPage.getContent().size());
        assertTrue(firstPage.getTotalElements() >= 3);

        var targetId = savedFirst.getId();
        assertEquals(1, jobRepository.transitionStatus(
                targetId, SimulationStatus.READY, SimulationStatus.IN_PROGRESS));
        assertEquals(SimulationStatus.IN_PROGRESS,
                jobRepository.findById(targetId).orElseThrow().getStatus());
        assertEquals(0, jobRepository.transitionStatus(
                targetId, SimulationStatus.READY, SimulationStatus.IN_PROGRESS));
        assertEquals(1, jobRepository.updateStatus(targetId, SimulationStatus.COMPLETED));
        assertEquals(SimulationStatus.COMPLETED,
                jobRepository.findById(targetId).orElseThrow().getStatus());
    }

    @Test
    void savesReportWithOrderedScreenshotJson() {
        var created = LocalDateTime.of(2026, 1, 2, 3, 4, 5);
        var screenshots = List.of(
                new ImageReport("first message", "/tmp/first.png"),
                new ImageReport("second message", "/tmp/second.png")
        );
        var report = new Report();
        report.setName("report-test");
        report.setDescription("report description");
        report.setStatus(SimulationStatus.IN_PROGRESS);
        report.setCreated(created);
        report.setCompleted(null);
        report.setScreenshots(screenshots);

        var saved = reportRepository.saveAndFlush(report);

        assertNotNull(saved.getId());
        assertFalse(saved.getId().isBlank());
        assertTrue(saved.getId().length() <= 36);
        var rawJson = jdbcTemplate.queryForObject(
                "select screenshots from report where id = ?",
                String.class,
                saved.getId());
        assertNotNull(rawJson);
        assertTrue(rawJson.contains("\"message\""));
        assertTrue(rawJson.contains("\"imagePath\""));
        assertTrue(rawJson.contains("first message"));
        assertTrue(rawJson.indexOf("first message") < rawJson.indexOf("second message"));

        var reloaded = reportRepository.findById(saved.getId()).orElseThrow();
        assertEquals(screenshots, reloaded.getScreenshots());
        assertEquals(created, reloaded.getCreated());
        assertNull(reloaded.getCompleted());
        assertEquals("report-test", reloaded.getName());
        assertEquals(SimulationStatus.IN_PROGRESS, reloaded.getStatus());
    }

    @Test
    void emptyScreenshotsPersistAsEmptyJsonArray() {
        var report = new Report();
        report.setName("empty-report");
        report.setStatus(SimulationStatus.COMPLETED);
        report.setCreated(LocalDateTime.of(2026, 2, 3, 4, 5, 6));
        report.setCompleted(LocalDateTime.of(2026, 2, 3, 4, 6, 7));
        report.setScreenshots(new ArrayList<>());

        var saved = reportRepository.saveAndFlush(report);

        var rawJson = jdbcTemplate.queryForObject(
                "select screenshots from report where id = ?",
                String.class,
                saved.getId());
        assertEquals("[]", rawJson);
        var reloaded = reportRepository.findById(saved.getId()).orElseThrow();
        assertTrue(reloaded.getScreenshots().isEmpty());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void rollbackLeavesNoPersistedJob() {
        var name = "rollback-job-" + suffix();
        var transactionTemplate = new TransactionTemplate(transactionManager);

        transactionTemplate.executeWithoutResult(status -> {
            var job = job(name, "RollbackClazz" + suffix());
            jobRepository.saveAndFlush(job);
            assertTrue(jobRepository.existsByName(name));
            status.setRollbackOnly();
        });

        assertFalse(jobRepository.existsByName(name));
        var count = jdbcTemplate.queryForObject(
                "select count(*) from automation_testing_speedoh where name = ?",
                Integer.class,
                name);
        assertEquals(0, count);
    }

    private static AutomationTestingSpeedoh job(String name, String clazzJndi) {
        var job = new AutomationTestingSpeedoh();
        job.setName(name);
        job.setDescription("description");
        job.setStatus(SimulationStatus.READY);
        job.setExpression("0 0 12 * * ?");
        job.setClazzJndi(clazzJndi);
        return job;
    }

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
