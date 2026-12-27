package ru.ido.messaging;

import jakarta.jms.Topic;
import org.apache.activemq.artemis.api.core.QueueConfiguration;
import org.apache.activemq.artemis.api.core.RoutingType;
import org.apache.activemq.artemis.core.config.CoreAddressConfiguration;
import org.apache.activemq.artemis.core.settings.impl.AddressSettings;
import org.apache.activemq.artemis.jms.client.ActiveMQTopic;
import org.springframework.boot.autoconfigure.jms.artemis.ArtemisConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
public class MessagingConfig {
    static final String TOPIC = "ido.changes";
    static final String AUDIT = "ido.audit";
    static final String MAIL = "ido.mail";

    @Bean
    Topic changes() {
        return new ActiveMQTopic(TOPIC);
    }

    @Bean
    ArtemisConfigurationCustomizer subscriptions() {
        return broker -> {
            var address = new CoreAddressConfiguration().setName(TOPIC).addRoutingType(RoutingType.MULTICAST);
            for (String name : new String[]{AUDIT, MAIL}) {
                address.addQueueConfig(QueueConfiguration.of(name).setAddress(TOPIC)
                        .setRoutingType(RoutingType.MULTICAST).setDurable(true));
            }
            broker.addAddressConfiguration(address);
            broker.addAddressSetting(TOPIC, new AddressSettings()
                    .setRedeliveryDelay(2000).setMaxDeliveryAttempts(-1));
        };
    }
}
