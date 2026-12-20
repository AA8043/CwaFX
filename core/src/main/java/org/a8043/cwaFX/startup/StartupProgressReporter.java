package org.a8043.cwaFX.startup;

import cn.hutool.json.JSONObject;
import org.a8043.cwaFX.container.BeanLifecycle;

import java.io.PrintStream;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Coordinates framework startup progress; bean initializers receive {@link StartupProgress}.
 */
public final class StartupProgressReporter {
    private static final int SCALE = 6;
    private static final BigDecimal MAX_IN_PROGRESS = new BigDecimal("0.999999");
    private static final Pattern LINE_BREAK = Pattern.compile("\\R");

    public enum Stage {
        JAVAFX("javafx", 10, "Starting JavaFX"),
        CLASS_SCAN("class-scan", 10, "Scanning classes"),
        BEAN_CREATION("bean-creation", 10, "Creating beans"),
        DEPENDENCY_INJECTION("dependency-injection", 15, "Injecting dependencies and loading settings"),
        BEAN_INITIALIZATION("bean-initialization", 50, "Initializing beans"),
        FINALIZATION("finalization", 5, "Finishing startup");

        final String key;
        final BigDecimal defaultWeight;
        final String operation;

        Stage(String key, int defaultWeight, String operation) {
            this.key = key;
            this.defaultWeight = BigDecimal.valueOf(defaultWeight);
            this.operation = operation;
        }
    }

    private final Map<Stage, BigDecimal> stageWeights = new EnumMap<>(Stage.class);
    private final BigDecimal totalStageWeight;
    private final JSONObject configuredBeanWeights;
    private final Map<Object, BigDecimal> beanWeights = new IdentityHashMap<>();
    private BigDecimal totalBeanWeight = BigDecimal.ZERO;
    private BigDecimal completedBeanWeight = BigDecimal.ZERO;
    private BigDecimal completedStageWeight = BigDecimal.ZERO;
    private Stage stage;
    private String operation;

    public static StartupProgressReporter fromAppConfig(JSONObject config) {
        if (config.get("startup-progress-report") instanceof JSONObject report
            && Boolean.TRUE.equals(report.get("enabled"))) {
            return new StartupProgressReporter(report);
        }
        return null;
    }

    private StartupProgressReporter(JSONObject config) {
        Object configuredStageWeights = config.get("weights");
        for (Stage entry : Stage.values()) {
            stageWeights.put(entry, weight(configuredStageWeights, entry.key, entry.defaultWeight));
        }
        if (sum(stageWeights).signum() == 0) {
            stageWeights.replaceAll((entry, ignored) -> entry.defaultWeight);
        }
        totalStageWeight = sum(stageWeights);
        configuredBeanWeights = config.get("bean-weights") instanceof JSONObject weights ? weights : null;
    }

    public synchronized void startStage(Stage next) {
        if (stage != null) completedStageWeight = completedStageWeight.add(stageWeights.get(stage));
        stage = next;
        operation = next.operation;
        writeProgress();
    }

    public synchronized void scheduleBeans(List<Object> beans) {
        for (Object bean : beans) {
            beanWeights.put(bean, weight(configuredBeanWeights, bean.getClass().getName(), BigDecimal.ONE));
        }
        if (sum(beanWeights).signum() == 0) {
            beanWeights.replaceAll((bean, ignored) -> BigDecimal.ONE);
        }
        totalBeanWeight = sum(beanWeights);
    }

    public void initializeBean(Object bean, List<Method> methods) {
        String previousOperation = beginBean(bean);
        boolean initialized = false;
        try {
            for (Method method : methods) {
                CallbackProgress progress = new CallbackProgress(this);
                try {
                    BeanLifecycle.invokeInitializer(method, bean, progress);
                } finally {
                    synchronized (this) {
                        progress.reporter = null;
                    }
                }
            }
            initialized = true;
        } finally {
            endBean(bean, previousOperation, initialized);
        }
    }

    private synchronized String beginBean(Object bean) {
        String previousOperation = operation;
        operation = "Initializing " + bean.getClass().getName();
        writeProgress();
        return previousOperation;
    }

    private synchronized void endBean(Object bean, String previousOperation, boolean initialized) {
        operation = previousOperation;
        if (initialized) {
            BigDecimal weight = beanWeights.remove(bean);
            if (weight != null) completedBeanWeight = completedBeanWeight.add(weight);
            writeProgress();
        }
    }

    private synchronized void setOperation(CallbackProgress progress, String text) {
        if (progress.reporter == this) {
            operation = LINE_BREAK.matcher(text).replaceAll(" ");
            writeProgress();
        }
    }

    public synchronized void complete() {
        writeLine("1", "Startup complete");
    }

    private void writeProgress() {
        BigDecimal numerator = completedStageWeight;
        BigDecimal denominator = totalStageWeight;
        if (stage == Stage.BEAN_INITIALIZATION && totalBeanWeight.signum() > 0) {
            numerator = numerator.multiply(totalBeanWeight)
                .add(stageWeights.get(stage).multiply(completedBeanWeight));
            denominator = denominator.multiply(totalBeanWeight);
        }
        BigDecimal progress = numerator.divide(denominator, SCALE, RoundingMode.DOWN).min(MAX_IN_PROGRESS);
        writeLine(progress.stripTrailingZeros().toPlainString(), operation);
    }

    private static void writeLine(String progress, String operation) {
        PrintStream stdout = System.out;
        stdout.println("[STARTUP-PROGRESS]" + progress + ',' + operation);
        stdout.flush();
    }

    private static BigDecimal weight(Object weights, String key, BigDecimal defaultWeight) {
        if (weights instanceof JSONObject object && object.get(key) instanceof Number number) {
            try {
                BigDecimal value = new BigDecimal(number.toString());
                if (value.signum() >= 0) return value;
            } catch (NumberFormatException ignored) {
                // Non-finite numbers are invalid weights.
            }
        }
        return defaultWeight;
    }

    private static BigDecimal sum(Map<?, BigDecimal> weights) {
        return weights.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static final class CallbackProgress implements StartupProgress {
        private volatile StartupProgressReporter reporter;

        private CallbackProgress(StartupProgressReporter reporter) {
            this.reporter = reporter;
        }

        @Override
        public void setOperation(String operation) {
            StartupProgressReporter activeReporter = reporter;
            if (activeReporter != null) activeReporter.setOperation(this, operation);
        }
    }
}
