package com.roucoux.cairn.kafka.config;

import com.roucoux.cairn.events.Topics;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration(proxyBeanMethods = false)
class TopicsConfig {

    private static final int PARTITIONS = 1;
    private static final short REPLICATION_FACTOR = 1;
    private static final String RETENTION_MS = "604800000";

    @Bean
    NewTopic portfolioTopic() {
        return topic(Topics.PORTFOLIO);
    }

    @Bean
    NewTopic alertsTopic() {
        return topic(Topics.ALERTS);
    }

    @Bean
    NewTopic alertsDeadLetterTopic() {
        return topic(Topics.ALERTS_DLT);
    }

    private static NewTopic topic(String name) {
        return TopicBuilder.name(name)
                .partitions(PARTITIONS)
                .replicas(REPLICATION_FACTOR)
                .config(TopicConfig.RETENTION_MS_CONFIG, RETENTION_MS)
                .build();
    }
}
