package com.roucoux.cairn.kafka.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.roucoux.cairn.events.Topics;
import java.util.Arrays;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;

class TopicsConfigTest {

    private final TopicsConfig config = new TopicsConfig();

    @Test
    void declaresThePortfolioTopic() {
        NewTopic topic = config.portfolioTopic();

        assertThat(topic.name()).isEqualTo(Topics.PORTFOLIO);
        assertThat(topic.numPartitions()).isEqualTo(1);
        assertThat(topic.replicationFactor()).isEqualTo((short) 1);
        assertThat(topic.configs()).containsEntry(TopicConfig.RETENTION_MS_CONFIG, "604800000");
    }

    @Test
    void declaresOnlyThePortfolioTopic() {
        long topicBeans = Arrays.stream(TopicsConfig.class.getDeclaredMethods())
                .filter(method -> method.isAnnotationPresent(Bean.class))
                .filter(method -> method.getReturnType() == NewTopic.class)
                .count();

        assertThat(topicBeans).isEqualTo(1);
    }
}
