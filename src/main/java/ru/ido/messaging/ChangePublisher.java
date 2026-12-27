package ru.ido.messaging;

import jakarta.jms.Topic;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ChangePublisher {
    private final JdbcTemplate db;
    private final JmsTemplate jms;
    private final Topic changes;

    public ChangePublisher(JdbcTemplate db, JmsTemplate jms, Topic changes) {
        this.db = db;
        this.jms = jms;
        this.changes = changes;
    }

    private record Pending(long id, String payload) {}

    @Scheduled(fixedDelayString = "${ido.publish-delay:500}")
    public void publish() {
        var pending = db.query("select id, payload from change_outbox order by id limit 100",
                (rs, i) -> new Pending(rs.getLong("id"), rs.getString("payload")));
        for (Pending row : pending) {
            jms.send(changes, session -> {
                var message = session.createTextMessage(row.payload());
                message.setJMSType(Change.TYPE);
                return message;
            });
            db.update("delete from change_outbox where id = ?", row.id());
        }
    }
}
