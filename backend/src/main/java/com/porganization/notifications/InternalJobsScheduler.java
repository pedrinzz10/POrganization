package com.porganization.notifications;

import com.porganization.finance.recurring.ScheduledNoticeService;
import com.porganization.integrations.google.GoogleImportService;
import com.porganization.integrations.google.GoogleSyncService;
import com.porganization.tasks.TaskReminderDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Jobs agendados dentro da API (VPS), no lugar do cron externo. Só existe com
 * porganization.jobs.internal-dispatch=true (falso por padrão). Cada job tem o seu try/catch:
 * a falha de um é logada e não impede os outros do mesmo ciclo.
 */
@Component
@ConditionalOnProperty(name = "porganization.jobs.internal-dispatch", havingValue = "true")
public class InternalJobsScheduler {

    private static final Logger log = LoggerFactory.getLogger(InternalJobsScheduler.class);

    private final ReminderDispatcher reminders;
    private final DailyDigestService digests;
    private final ScheduledNoticeService scheduledNotices;
    private final TaskReminderDispatcher taskReminders;
    private final GoogleSyncService googleSync;
    private final GoogleImportService googleImport;

    public InternalJobsScheduler(ReminderDispatcher reminders, DailyDigestService digests,
            ScheduledNoticeService scheduledNotices, TaskReminderDispatcher taskReminders,
            GoogleSyncService googleSync, GoogleImportService googleImport) {
        this.reminders = reminders;
        this.digests = digests;
        this.scheduledNotices = scheduledNotices;
        this.taskReminders = taskReminders;
        this.googleSync = googleSync;
        this.googleImport = googleImport;
    }

    /** Ciclo curto (5 min): lembretes, resumos diários, aviso dos agendados e lembretes das tarefas. */
    @Scheduled(fixedDelayString = "${porganization.jobs.short-cycle:PT5M}")
    public void shortCycle() {
        executar("lembretes", reminders::dispatch);
        executar("resumos diários", digests::run);
        executar("aviso dos agendados", scheduledNotices::run);
        executar("lembretes das tarefas", taskReminders::run);
    }

    /** Ciclo longo (10 min): sincronização e importação do Google. */
    @Scheduled(fixedDelayString = "${porganization.jobs.long-cycle:PT10M}")
    public void longCycle() {
        executar("sincronização do Google", googleSync::retryPending);
        executar("importação do Google", googleImport::importAll);
    }

    private void executar(String nome, Runnable job) {
        try {
            job.run();
        } catch (RuntimeException e) {
            log.error("Falha no job agendado '{}': {}", nome, e.getMessage(), e);
        }
    }
}
