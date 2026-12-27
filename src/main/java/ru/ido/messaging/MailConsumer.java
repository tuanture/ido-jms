package ru.ido.messaging;

import jakarta.jms.JMSException;
import jakarta.jms.Message;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jms.annotation.JmsListener;
import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.stereotype.Component;
import ru.ido.model.OrderKind;

@Component
public class MailConsumer {
    private final ChangeReader reader;
    private final JdbcTemplate db;
    private final MailSender sender;
    private final String from;
    private final String[] recipients;

    public MailConsumer(ChangeReader reader, JdbcTemplate db, MailSender sender,
                        @Value("${ido.mail.from}") String from, @Value("${ido.mail.to}") String[] recipients) {
        this.reader = reader;
        this.db = db;
        this.sender = sender;
        this.from = from;
        this.recipients = recipients;
    }

    @JmsListener(destination = MessagingConfig.TOPIC + "::" + MessagingConfig.MAIL)
    public void receive(Message message) throws JMSException {
        reader.read(message).filter(event -> event.entity() == Change.Entity.EducationOrder
                && event.operation() == Change.Operation.UPDATE && event.fields().get("posted").booleanValue())
                .ifPresent(this::notifyOffice);
    }

    private void notifyOffice(Change event) {
        if (db.queryForObject("select count(*) from sent_notifications where event_id = ?",
                Integer.class, event.eventId()) != 0) return;

        var fields = event.fields();
        String kind = switch (OrderKind.valueOf(fields.get("kind").asText())) {
            case ADMIT -> "Зачисление";
            case EXPEL -> "Отчисление";
            case LEAVE -> "Академический отпуск";
            case RETURN -> "Выход из отпуска";
            case ISSUE -> "Выдача документа";
        };
        var mail = new SimpleMailMessage();
        mail.setFrom(from);
        mail.setTo(recipients);
        mail.setSubject("ИДО · Проведён приказ № " + fields.get("number").asText().replaceAll("[\\r\\n]+", " "));
        mail.setText("%s. Приказ № %s от %s проведён. Группа ID %s, приказ ID %d."
                .formatted(kind, fields.get("number").asText(), fields.get("issuedOn").asText(),
                        fields.get("group").asText(), event.entityId()));
        sender.send(mail);
        db.update("insert into sent_notifications(event_id) values (?)", event.eventId());
    }
}
