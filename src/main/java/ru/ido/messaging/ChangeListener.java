package ru.ido.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.PostPersist;
import jakarta.persistence.PostRemove;
import jakarta.persistence.PostUpdate;
import org.hibernate.Hibernate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import ru.ido.model.BaseEntity;

import java.time.Instant;
import java.util.UUID;

@Component
public class ChangeListener {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public ChangeListener(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    @PostPersist
    public void inserted(BaseEntity row) { capture(row, Change.Operation.INSERT); }

    @PostUpdate
    public void updated(BaseEntity row) { capture(row, Change.Operation.UPDATE); }

    @PostRemove
    public void deleted(BaseEntity row) { capture(row, Change.Operation.DELETE); }

    private void capture(BaseEntity row, Change.Operation operation) {
        ObjectNode fields = json.valueToTree(row);
        fields.remove("id");
        fields.properties().forEach(entry -> {
            if (entry.getValue().isObject()) entry.setValue(entry.getValue().get("id"));
        });
        var entity = Change.Entity.valueOf(Hibernate.getClass(row).getSimpleName());
        var event = new Change(UUID.randomUUID(), Instant.now(), operation, entity, row.getId(), fields);
        try {
            db.update("insert into change_outbox(payload) values (?)", json.writeValueAsString(event));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Не удалось записать событие", e);
        }
    }
}
