package io.github.devpulse.execution.workflow;

import com.typesafe.config.Config;
import com.typesafe.config.ConfigException;
import io.github.devpulse.execution.workflow.ExpressionEngine.Condition;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

final class TaskReferences {
    private final TaskDefinition task;
    private final Config source;
    private final Map<String, TaskDefinition> registers;
    private final Set<String> reads = new LinkedHashSet<>();
    private final Set<String> variables = new LinkedHashSet<>();
    private Set<String> ancestors;

    TaskReferences(TaskDefinition task, Config source, Map<String, TaskDefinition> registers) {
        this.task = task;
        this.source = source;
        this.registers = registers;
    }

    Set<String> validate(WorkflowPlan plan) {
        if (task.loop() instanceof TaskDefinition.Loop.Reference reference) {
            check(plan, "loop", reference.template());
        }
        check(plan, "name", task.name());
        check(plan, "when", task.when());
        check(plan, "until", task.until());
        if (task.loopControl() != null)
            check(plan, "loop_control.label", task.loopControl().label());
        switch (task.action()) {
            case TaskAction.Shell shell -> {
                check(plan, "shell", shell.script());
                checkShellCommon(
                        plan,
                        shell.environment(),
                        shell.chdir(),
                        shell.creates(),
                        shell.removes(),
                        shell.failedWhen());
            }
            case TaskAction.Command command -> {
                check(plan, "command", command.command());
                command.argv().forEach(value -> check(plan, "command", value));
                checkShellCommon(
                        plan,
                        command.environment(),
                        command.chdir(),
                        command.creates(),
                        command.removes(),
                        command.failedWhen());
            }
            case TaskAction.Daemon daemon -> {
                check(plan, "daemon.run", daemon.run());
                check(plan, "daemon.ready.cmd", daemon.ready());
                check(plan, "daemon.stop", daemon.stop());
            }
            case TaskAction.Debug debug -> check(plan, "debug", debug.message());
            case TaskAction.Fail fail -> check(plan, "fail", fail.message());
            case TaskAction.Assert assertion -> {
                check(plan, "assert.that", assertion.that());
                check(plan, "assert.msg", assertion.message());
            }
            case TaskAction.Meta ignored -> {}
        }
        return Set.copyOf(reads);
    }

    private void checkShellCommon(
            WorkflowPlan plan,
            Map<String, Template> environment,
            Template chdir,
            Template creates,
            Template removes,
            Condition failedWhen) {
        check(plan, "args.chdir", chdir);
        check(plan, "args.creates", creates);
        check(plan, "args.removes", removes);
        environment.forEach((key, template) -> check(plan, "environment." + key, template));
        check(plan, "failed_when", failedWhen);
    }

    Set<String> variables() {
        return Set.copyOf(variables);
    }

    private void check(WorkflowPlan plan, String field, Template template) {
        if (template != null) template.references().forEach(path -> check(plan, field, path));
    }

    private void check(WorkflowPlan plan, String field, Condition condition) {
        if (condition != null) condition.references().forEach(path -> check(plan, field, path));
    }

    private void check(WorkflowPlan plan, String field, String path) {
        var parts = path.split("\\.", 3);
        var name = parts[0];
        if ((name.equals("item") || name.equals("loop"))
                && (task.loop() == null || field.equals("loop"))) {
            throw invalid(field, name + " requires a current loop item.");
        }
        if (name.equals("result") && !field.equals("until") && !field.equals("failed_when")) {
            throw invalid(field, "result is only available in until and failed_when.");
        }
        var producer = registers.get(name);
        if (producer == null) {
            if (!field.equals("name")) variables.add(name);
            return;
        }
        if (ancestors == null) ancestors = plan.ancestors(task.id());
        if (!ancestors.contains(producer.id())) {
            throw invalid(field, "Register " + name + " must come from an ancestor via needs.");
        }
        if (parts.length == 3
                && parts[1].equals("outputs")
                && (producer.loop() != null
                        || !(producer.action() instanceof TaskAction.Shell shell)
                        || !shell.outputs().contains(parts[2]))) {
            throw invalid(field, "Undeclared output: " + path);
        }
        reads.add(name);
    }

    private ConfigException.BadValue invalid(String field, String message) {
        return new ConfigException.BadValue(
                source.getValue(field).origin(), task.id() + "." + field, message);
    }
}
