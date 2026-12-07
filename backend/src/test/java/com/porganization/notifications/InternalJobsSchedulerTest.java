package com.porganization.notifications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.porganization.finance.recurring.ScheduledNoticeService;
import com.porganization.integrations.google.GoogleImportService;
import com.porganization.integrations.google.GoogleSyncService;
import com.porganization.tasks.TaskReminderDispatcher;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.IntervalTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.stereotype.Component;

/**
 * V07: jobs agendados dentro da API. O scheduler só existe com porganization.jobs.internal-dispatch=true;
 * o ciclo curto roda lembretes, resumos, aviso dos agendados e lembretes das tarefas, o longo roda a
 * sincronização e a importação do Google, e a falha de um job não impede os seguintes.
 */
@ExtendWith(OutputCaptureExtension.class)
class InternalJobsSchedulerTest {

    private static final String DISPATCH = "porganization.jobs.internal-dispatch";
    /** fixedDelayString no formato ${<propriedade>:<padrão>}. */
    private static final Pattern PLACEHOLDER = Pattern.compile("^\\$\\{([\\w.-]+):([^}]+)}$");

    private final ReminderDispatcher reminders = mock(ReminderDispatcher.class);
    private final DailyDigestService digests = mock(DailyDigestService.class);
    private final ScheduledNoticeService scheduledNotices = mock(ScheduledNoticeService.class);
    private final TaskReminderDispatcher taskReminders = mock(TaskReminderDispatcher.class);
    private final GoogleSyncService googleSync = mock(GoogleSyncService.class);
    private final GoogleImportService googleImport = mock(GoogleImportService.class);

    @BeforeEach
    void resultadosPadrao() {
        when(reminders.dispatch()).thenReturn(new ReminderDispatcher.Result(0, 0));
    }

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withBean(ReminderDispatcher.class, () -> reminders)
                .withBean(DailyDigestService.class, () -> digests)
                .withBean(ScheduledNoticeService.class, () -> scheduledNotices)
                .withBean(TaskReminderDispatcher.class, () -> taskReminders)
                .withBean(GoogleSyncService.class, () -> googleSync)
                .withBean(GoogleImportService.class, () -> googleImport)
                .withUserConfiguration(InternalJobsScheduler.class);
    }

    // T1 (CA1)

    @Test
    void comInternalDispatchTrueOSchedulerExiste() {
        assertThat(AnnotatedElementUtils.hasAnnotation(InternalJobsScheduler.class, Component.class))
                .as("InternalJobsScheduler deve ter @Component (ou estereótipo equivalente)")
                .isTrue();
        runner().withPropertyValues(DISPATCH + "=true")
                .run(ctx -> assertThat(ctx).hasNotFailed().hasSingleBean(InternalJobsScheduler.class));
    }

    @Test
    void comInternalDispatchFalseOSchedulerNaoExiste() {
        runner().withPropertyValues(DISPATCH + "=false")
                .run(ctx -> assertThat(ctx).hasNotFailed().doesNotHaveBean(InternalJobsScheduler.class));
    }

    @Test
    void semAPropriedadeOSchedulerNaoExiste() {
        runner().run(ctx -> assertThat(ctx).hasNotFailed().doesNotHaveBean(InternalJobsScheduler.class));
    }

    @Test
    void applicationYmlDesligaOSchedulerPorPadrao() {
        runner().withInitializer(new ConfigDataApplicationContextInitializer())
                .run(ctx -> assertThat(ctx).hasNotFailed().doesNotHaveBean(InternalJobsScheduler.class));
    }

    @Test
    void applicationYmlConfiguraPoolDeAgendamentoCom2Threads() {
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx.getEnvironment().getProperty("spring.task.scheduling.pool.size", Integer.class))
                            .as("spring.task.scheduling.pool.size em application.yml")
                            .isEqualTo(2);
                });
    }

    @Test
    void cicloCurtoChamaOsQuatroJobsENaoOGoogle() {
        runner().withPropertyValues(DISPATCH + "=true").run(ctx -> {
            ctx.getBean(InternalJobsScheduler.class).shortCycle();

            verify(reminders).dispatch();
            verify(digests).run();
            verify(scheduledNotices).run();
            verify(taskReminders).run();
            verifyNoInteractions(googleSync, googleImport);
        });
    }

    @Test
    void cicloLongoChamaSyncEImportDoGoogleESoEles() {
        runner().withPropertyValues(DISPATCH + "=true").run(ctx -> {
            ctx.getBean(InternalJobsScheduler.class).longCycle();

            verify(googleSync).retryPending();
            verify(googleImport).importAll();
            verifyNoInteractions(reminders, digests, scheduledNotices, taskReminders);
        });
    }

    // T2 (CA2)

    @Test
    void falhaDosLembretesNaoImpedeOsOutrosJobsEVaiParaOLog(CapturedOutput output) {
        when(reminders.dispatch()).thenThrow(new RuntimeException("SMTP fora do ar"));

        runner().withPropertyValues(DISPATCH + "=true").run(ctx -> {
            InternalJobsScheduler scheduler = ctx.getBean(InternalJobsScheduler.class);

            assertThatCode(scheduler::shortCycle).doesNotThrowAnyException();

            verify(digests).run();
            verify(scheduledNotices).run();
            verify(taskReminders).run();
        });
        assertThat(output).containsIgnoringCase("lembretes").contains("SMTP fora do ar");
    }

    @Test
    void falhaNosDemaisJobsDoCicloCurtoNaoImpedeOsSeguintesEVaiParaOLog(CapturedOutput output) {
        when(digests.run()).thenThrow(new RuntimeException("erro nos resumos"));
        when(scheduledNotices.run()).thenThrow(new RuntimeException("erro nos agendados"));
        when(taskReminders.run()).thenThrow(new RuntimeException("erro nas tarefas"));

        runner().withPropertyValues(DISPATCH + "=true").run(ctx -> {
            InternalJobsScheduler scheduler = ctx.getBean(InternalJobsScheduler.class);

            assertThatCode(scheduler::shortCycle).doesNotThrowAnyException();

            verify(reminders).dispatch();
            verify(digests).run();
            verify(scheduledNotices).run();
            verify(taskReminders).run();
        });
        assertThat(output)
                .contains("erro nos resumos")
                .contains("erro nos agendados")
                .contains("erro nas tarefas");
    }

    @Test
    void falhaDaSincronizacaoNaoImpedeAImportacaoDoGoogleEVaiParaOLog(CapturedOutput output) {
        when(googleSync.retryPending()).thenThrow(new RuntimeException("Google fora do ar"));

        runner().withPropertyValues(DISPATCH + "=true").run(ctx -> {
            InternalJobsScheduler scheduler = ctx.getBean(InternalJobsScheduler.class);

            assertThatCode(scheduler::longCycle).doesNotThrowAnyException();

            verify(googleImport).importAll();
        });
        assertThat(output).containsIgnoringCase("google").contains("Google fora do ar");
    }

    @Test
    void falhaDaImportacaoDoGoogleNaoPropagaEVaiParaOLog(CapturedOutput output) {
        when(googleImport.importAll()).thenThrow(new RuntimeException("importação do Google falhou"));

        runner().withPropertyValues(DISPATCH + "=true").run(ctx -> {
            InternalJobsScheduler scheduler = ctx.getBean(InternalJobsScheduler.class);

            assertThatCode(scheduler::longCycle).doesNotThrowAnyException();

            verify(googleSync).retryPending();
            verify(googleImport).importAll();
        });
        assertThat(output).containsIgnoringCase("google").contains("importação do Google falhou");
    }

    // T3 (CA3)

    @Test
    void cicloCurtoUsaFixedDelayDe5MinConfiguravelESemFixedRate() throws Exception {
        Scheduled scheduled = scheduledDe("shortCycle");

        assertSoFixedDelayString(scheduled);
        assertThat(padrao(scheduled)).isEqualTo("PT5M");
    }

    @Test
    void cicloLongoUsaFixedDelayDe10MinConfiguravelESemFixedRate() throws Exception {
        Scheduled scheduled = scheduledDe("longCycle");

        assertSoFixedDelayString(scheduled);
        assertThat(padrao(scheduled)).isEqualTo("PT10M");
    }

    @Test
    void osDoisCiclosTemPropriedadesDiferentes() throws Exception {
        assertThat(chave(scheduledDe("shortCycle"))).isNotEqualTo(chave(scheduledDe("longCycle")));
    }

    @Test
    void comAgendamentoLigadoOsCiclosSaoFixedDelayDe5E10Min() {
        runner().withUserConfiguration(Agendamento.class).withPropertyValues(DISPATCH + "=true")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertIntervalos(ctx.getBean(ScheduledTaskHolder.class).getScheduledTasks(),
                            Duration.ofMinutes(5), Duration.ofMinutes(10));
                });
    }

    @Test
    void osIntervalosSaoSobrescritosPelasPropriedades() throws Exception {
        String curta = chave(scheduledDe("shortCycle"));
        String longa = chave(scheduledDe("longCycle"));

        runner().withUserConfiguration(Agendamento.class)
                .withPropertyValues(DISPATCH + "=true", curta + "=PT7M", longa + "=PT13M")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertIntervalos(ctx.getBean(ScheduledTaskHolder.class).getScheduledTasks(),
                            Duration.ofMinutes(7), Duration.ofMinutes(13));
                });
    }

    private static Scheduled scheduledDe(String metodo) throws NoSuchMethodException {
        Method method = InternalJobsScheduler.class.getMethod(metodo);
        Scheduled scheduled = method.getAnnotation(Scheduled.class);
        assertThat(scheduled).as("@Scheduled em InternalJobsScheduler.%s()", metodo).isNotNull();
        return scheduled;
    }

    private static void assertSoFixedDelayString(Scheduled scheduled) {
        assertThat(scheduled.fixedRate()).as("fixedRate").isEqualTo(-1L);
        assertThat(scheduled.fixedRateString()).as("fixedRateString").isEmpty();
        assertThat(scheduled.cron()).as("cron").isEmpty();
        assertThat(scheduled.fixedDelay()).as("fixedDelay fixo, sem propriedade").isEqualTo(-1L);
        assertThat(scheduled.fixedDelayString()).as("fixedDelayString").matches(PLACEHOLDER);
    }

    private static Matcher placeholder(Scheduled scheduled) {
        Matcher matcher = PLACEHOLDER.matcher(scheduled.fixedDelayString());
        assertThat(matcher.matches())
                .as("fixedDelayString '%s' no formato ${<propriedade>:<padrão>}", scheduled.fixedDelayString())
                .isTrue();
        return matcher;
    }

    private static String chave(Scheduled scheduled) {
        return placeholder(scheduled).group(1);
    }

    private static String padrao(Scheduled scheduled) {
        return placeholder(scheduled).group(2);
    }

    private static void assertIntervalos(Set<ScheduledTask> tasks, Duration... esperados) {
        assertThat(tasks).extracting(ScheduledTask::getTask)
                .hasSize(esperados.length)
                .allSatisfy(task -> assertThat(task).isInstanceOf(FixedDelayTask.class));
        assertThat(tasks).extracting(task -> ((IntervalTask) task.getTask()).getIntervalDuration())
                .containsExactlyInAnyOrder(esperados);
    }

    /** Liga o processamento de @Scheduled no contexto do teste. */
    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    static class Agendamento {
    }
}
