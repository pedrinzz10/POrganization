package com.porganization.notifications;

import com.porganization.finance.recurring.ScheduledNoticeService;
import com.porganization.integrations.google.GoogleImportService;
import com.porganization.integrations.google.GoogleSyncService;
import com.porganization.tasks.TaskReminderDispatcher;

/**
 * Esqueleto da V07 (fase red): jobs agendados dentro da API, ligados por
 * porganization.jobs.internal-dispatch=true. Sem implementação ainda.
 */
public class InternalJobsScheduler {

    public InternalJobsScheduler(ReminderDispatcher reminders, DailyDigestService digests,
            ScheduledNoticeService scheduledNotices, TaskReminderDispatcher taskReminders,
            GoogleSyncService googleSync, GoogleImportService googleImport) {
    }

    /** Ciclo curto (5 min): lembretes, resumos diários, aviso dos agendados e lembretes das tarefas. */
    public void shortCycle() {
        throw new UnsupportedOperationException("V07 não implementada");
    }

    /** Ciclo longo (10 min): sincronização e importação do Google. */
    public void longCycle() {
        throw new UnsupportedOperationException("V07 não implementada");
    }
}
