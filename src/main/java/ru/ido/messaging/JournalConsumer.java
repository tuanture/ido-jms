package ru.ido.messaging;

import jakarta.jms.JMSException;
import jakarta.jms.Message;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jms.annotation.JmsListener;
import org.springframework.stereotype.Component;

import java.time.ZoneOffset;

@Component
public class JournalConsumer {
    private final ChangeReader reader;
    private final JdbcTemplate db;

    public JournalConsumer(ChangeReader reader, JdbcTemplate db) {
        this.reader = reader;
        this.db = db;
    }

    @JmsListener(destination = MessagingConfig.TOPIC + "::" + MessagingConfig.AUDIT)
    public void receive(Message message) throws JMSException {
        reader.read(message).ifPresent(event -> {
            try {
                db.update("""
                        insert into change_log(event_id, occurred_at, operation, entity_type, entity_id, details)
                        values (?, ?, ?, ?, ?, ?)
                        """, event.eventId(), event.occurredAt().atOffset(ZoneOffset.UTC), event.operation().name(),
                        event.entity().name(), event.entityId(), event.fields().toString());
            } catch (DuplicateKeyException ignored) {
            }
        });
    }
}
