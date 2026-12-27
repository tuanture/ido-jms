package ru.ido.messaging;

import com.fasterxml.jackson.databind.node.ObjectNode;
import ru.ido.model.EnrollmentStatus;
import ru.ido.model.OrderKind;
import ru.ido.model.ProgramKind;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record Change(UUID eventId, Instant occurredAt, Operation operation, Entity entity,
                     long entityId, ObjectNode fields) {
    public static final String TYPE = "ido.change.v1";

    public enum Operation { INSERT, UPDATE, DELETE }

    public enum Entity {
        Program("Программа", "title", "kind", "hours", "price"),
        StudyGroup("Группа", "code", "program", "startDate", "endDate", "capacity"),
        Student("Слушатель", "fullName", "birthDate"),
        Enrollment("Запись на обучение", "student", "group", "enrolledOn", "status"),
        Contract("Договор", "number", "signedOn", "enrollment", "payerName", "amount"),
        EducationOrder("Приказ", "number", "issuedOn", "group", "kind", "posted"),
        OrderItem("Строка приказа", "order", "enrollment", "group"),
        EducationDocument("Документ", "orderItem", "kind", "number", "registrationNumber", "issuedOn");

        public final String label;
        private final String[] required;

        Entity(String label, String... required) {
            this.label = label;
            this.required = required;
        }
    }

    public Change {
        if (eventId == null || occurredAt == null || operation == null || entity == null
                || entityId <= 0 || fields == null) {
            throw new IllegalArgumentException("Неверные реквизиты изменения");
        }
        for (String key : entity.required) {
            var value = fields.path(key);
            boolean valid = switch (key) {
                case "posted" -> value.isBoolean();
                case "hours", "capacity", "program", "student", "group", "order", "orderItem", "enrollment" ->
                        value.isIntegralNumber() && value.canConvertToLong() && value.asLong() > 0;
                case "price", "amount" -> value.isNumber() && value.decimalValue().signum() >= 0;
                case "birthDate", "issuedOn", "signedOn", "enrolledOn", "startDate", "endDate" -> {
                    LocalDate.parse(value.asText());
                    yield true;
                }
                default -> value.isTextual() && !value.asText().isBlank();
            };
            if (!valid) {
                throw new IllegalArgumentException("Некорректное поле " + key);
            }
        }
        switch (entity) {
            case EducationOrder -> OrderKind.valueOf(fields.get("kind").asText());
            case Program -> ProgramKind.valueOf(fields.get("kind").asText());
            case Enrollment -> EnrollmentStatus.valueOf(fields.get("status").asText());
        }
    }
}
