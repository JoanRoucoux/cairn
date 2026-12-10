package com.roucoux.cairn.batch.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.roucoux.cairn.domain.model.AssetClass;
import com.roucoux.cairn.domain.model.event.RefreshTrigger;
import com.roucoux.cairn.domain.port.in.AnnounceQuotesUseCase;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.step.StepExecution;

class QuoteAnnouncementListenerTest {

    @Test
    void announcesTheRefreshCompletionOnceWithTheStepsCountersAndTheJobsAssetClasses() {
        RecordingAnnounceUseCase announce = new RecordingAnnounceUseCase();
        QuoteAnnouncementListener listener = new QuoteAnnouncementListener(announce);
        StepExecution stepExecution = stepExecutionOf("ETF,CRYPTO");
        stepExecution.setWriteCount(18);
        stepExecution.setReadSkipCount(1);
        stepExecution.setProcessSkipCount(2);
        stepExecution.setWriteSkipCount(0);

        listener.afterStep(stepExecution);

        assertThat(announce.completions())
                .containsExactly(
                        new Completion(Set.of(AssetClass.ETF, AssetClass.CRYPTO), 18, 3, RefreshTrigger.BATCH));
    }

    private static StepExecution stepExecutionOf(String assetClasses) {
        JobParameters parameters = new JobParametersBuilder()
                .addString("assetClasses", assetClasses)
                .toJobParameters();
        JobInstance instance = new JobInstance(1L, "refreshQuotesJob");
        JobExecution jobExecution = new JobExecution(1L, instance, parameters);
        return new StepExecution("refreshQuotesStep", jobExecution);
    }

    private record Completion(Set<AssetClass> assetClasses, int refreshed, int failed, RefreshTrigger trigger) {}

    private static final class RecordingAnnounceUseCase implements AnnounceQuotesUseCase {
        private final List<Completion> completions = new ArrayList<>();

        @Override
        public void refreshCompleted(Set<AssetClass> assetClasses, int refreshed, int failed, RefreshTrigger trigger) {
            completions.add(new Completion(assetClasses, refreshed, failed, trigger));
        }

        List<Completion> completions() {
            return completions;
        }
    }
}
