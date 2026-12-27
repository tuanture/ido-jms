package ru.ido.web;

import com.icegreen.greenmail.util.GreenMail;
import jakarta.mail.MessagingException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import ru.ido.messaging.Change;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;

@Controller
public class JournalController {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private final JdbcTemplate db;
    private final ObjectProvider<GreenMail> mailbox;

    public JournalController(JdbcTemplate db, ObjectProvider<GreenMail> mailbox) {
        this.db = db;
        this.mailbox = mailbox;
    }

    public record Entry(String time, String operation, String entity, long id, String details, boolean notified) {}
    public record Letter(String subject, String recipients, String body) {}

    @GetMapping("/journal")
    public String journal(Model model) throws MessagingException, IOException {
        var entries = db.query("""
                select c.*, n.sent_at from change_log c left join sent_notifications n on n.event_id = c.event_id
                order by c.occurred_at desc, c.event_id limit 100
                """, (rs, i) -> new Entry(TIME.format(rs.getObject("occurred_at", OffsetDateTime.class)),
                rs.getString("operation"), Change.Entity.valueOf(rs.getString("entity_type")).label,
                rs.getLong("entity_id"), rs.getString("details"), rs.getObject("sent_at") != null));
        model.addAttribute("entries", entries);
        var local = mailbox.getIfAvailable();
        if (local != null) {
            var letters = new ArrayList<Letter>();
            var messages = local.getReceivedMessages();
            for (int i = messages.length - 1; i >= 0 && letters.size() < 10; i--) {
                var message = messages[i];
                var letter = new Letter(message.getSubject(), String.join(", ",
                        Arrays.stream(message.getAllRecipients()).map(Object::toString).toList()),
                        message.getContent().toString());
                if (!letters.contains(letter)) letters.add(letter);
            }
            model.addAttribute("letters", letters);
        }
        return "journal";
    }
}
