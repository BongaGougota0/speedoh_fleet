package automation.testing.speedoh.service;

import automation.testing.speedoh.exceptions.InvalidSimulationJobException;
import automation.testing.speedoh.quartz.QuartzProcessor;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.stereotype.Component;

import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

@Component
public class ScenarioClassResolver {

    private static final String QUARTZ_PACKAGE = "automation.testing.speedoh.quartz";
    private static final Pattern SIMPLE_NAME = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*$");

    public Class<? extends QuartzProcessor> resolve(String simpleName) {
        if (Objects.isNull(simpleName) || !SIMPLE_NAME.matcher(simpleName).matches()) {
            throw new InvalidSimulationJobException(
                    "clazzJndi must be a simple class name in " + QUARTZ_PACKAGE);
        }
        Class<?> candidate;
        try {
            candidate = Class.forName(
                    QUARTZ_PACKAGE + "." + simpleName,
                    false,
                    QuartzProcessor.class.getClassLoader()
            );
        } catch (ClassNotFoundException | LinkageError ex) {
            throw new InvalidSimulationJobException("Unknown scenario class: " + simpleName);
        }
        if (!QuartzProcessor.class.isAssignableFrom(candidate)
                || candidate.equals(QuartzProcessor.class)
                || Modifier.isAbstract(candidate.getModifiers())
                || candidate.isInterface()
                || !Modifier.isPublic(candidate.getModifiers())
                || !candidate.getSimpleName().equals(simpleName)
                || !Objects.equals(candidate.getPackageName(), QUARTZ_PACKAGE)) {
            throw new InvalidSimulationJobException(
                    "clazzJndi must name a concrete QuartzProcessor subclass in " + QUARTZ_PACKAGE);
        }
        return candidate.asSubclass(QuartzProcessor.class);
    }

    public List<String> listAvailable() {
        var provider = new ClassPathScanningCandidateComponentProvider(false);
        provider.addIncludeFilter(new AssignableTypeFilter(QuartzProcessor.class));
        return provider.findCandidateComponents(QUARTZ_PACKAGE)
                .stream()
                .map(BeanDefinition::getBeanClassName)
                .filter(Objects::nonNull)
                .map(ScenarioClassResolver::simpleName)
                .filter(this::isResolvable)
                .sorted()
                .toList();
    }

    private static String simpleName(String className) {
        return className.substring(className.lastIndexOf('.') + 1);
    }

    private boolean isResolvable(String simpleName) {
        try {
            resolve(simpleName);
            return true;
        } catch (InvalidSimulationJobException ex) {
            return false;
        }
    }
}
