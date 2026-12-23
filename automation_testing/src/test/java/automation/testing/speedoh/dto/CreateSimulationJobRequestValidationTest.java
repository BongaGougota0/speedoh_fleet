package automation.testing.speedoh.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreateSimulationJobRequestValidationTest {

    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void validRequestHasNoViolations() {
        var request = new CreateSimulationJobRequest(
                "job",
                "description",
                "0 0 12 * * ?",
                "SimulateDriverAdminChat"
        );
        assertTrue(VALIDATOR.validate(request).isEmpty());
    }

    @Test
    void nullDescriptionIsAllowed() {
        var request = new CreateSimulationJobRequest(
                "job",
                null,
                "0 0 12 * * ?",
                "SimulateDriverAdminChat"
        );
        assertTrue(VALIDATOR.validate(request).isEmpty());
    }

    @Test
    void blankAndTooLongNameAreRejected() {
        assertViolation(new CreateSimulationJobRequest(
                "   ", null, "0 0 12 * * ?", "SimulateDriverAdminChat"), "name");
        assertViolation(new CreateSimulationJobRequest(
                null, null, "0 0 12 * * ?", "SimulateDriverAdminChat"), "name");
        assertViolation(new CreateSimulationJobRequest(
                "n".repeat(256), null, "0 0 12 * * ?", "SimulateDriverAdminChat"), "name");
    }

    @Test
    void tooLongDescriptionIsRejected() {
        assertViolation(new CreateSimulationJobRequest(
                "job", "d".repeat(2001), "0 0 12 * * ?", "SimulateDriverAdminChat"), "description");
    }

    @Test
    void blankExpressionIsRejected() {
        assertViolation(new CreateSimulationJobRequest(
                "job", null, "   ", "SimulateDriverAdminChat"), "expression");
        assertViolation(new CreateSimulationJobRequest(
                "job", null, null, "SimulateDriverAdminChat"), "expression");
    }

    @Test
    void blankClazzJndiIsRejected() {
        assertViolation(new CreateSimulationJobRequest(
                "job", null, "0 0 12 * * ?", "   "), "clazzJndi");
        assertViolation(new CreateSimulationJobRequest(
                "job", null, "0 0 12 * * ?", null), "clazzJndi");
    }

    private static void assertViolation(CreateSimulationJobRequest request, String field) {
        Set<ConstraintViolation<CreateSimulationJobRequest>> violations = VALIDATOR.validate(request);
        assertEquals(1, violations.stream()
                .filter(violation -> violation.getPropertyPath().toString().equals(field))
                .count());
    }
}
