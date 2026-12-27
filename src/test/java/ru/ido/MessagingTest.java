package ru.ido;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.icegreen.greenmail.util.GreenMail;
import jakarta.jms.Topic;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import ru.ido.messaging.Change;
import ru.ido.model.Student;
import ru.ido.service.DataService;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:msg_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.username=sa", "spring.datasource.password=", "ido.mail.mode=local"
})
@AutoConfigureMockMvc
class MessagingTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired JmsTemplate jms;
    @Autowired Topic topic;
    @Autowired GreenMail mailbox;
    @Autowired DataService data;
    @Autowired TransactionTemplate tx;

    @Test
    void journalKeepsChangesFromBothInterfacesIncludingDeletedValues() throws Exception {
        var response = mvc.perform(post("/api/students").contentType(APPLICATION_JSON).content("""
                {"fullName":"Анна Иванова","birthDate":"2001-02-03"}
                """)).andExpect(status().isCreated()).andReturn().getResponse();
        long id = json.readTree(response.getContentAsByteArray()).get("id").asLong();
        mvc.perform(post("/records/student").contentType(APPLICATION_JSON).content("""
                {"id":%d,"fullName":"Анна Петрова","birthDate":"2001-02-03"}
                """.formatted(id))).andExpect(status().isOk());
        mvc.perform(delete("/api/students/" + id)).andExpect(status().isNoContent());

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            var changes = db.queryForList("""
                    select details from change_log where entity_type='Student' and entity_id=? and operation='DELETE'
                    """, String.class, id);
            assertThat(changes).singleElement().asString().contains("Анна Петрова");
            assertThat(db.queryForList("""
                    select operation from change_log where entity_type='Student' and entity_id=?
                    """, String.class, id)).containsExactlyInAnyOrder("INSERT", "UPDATE", "DELETE");
        });
        mvc.perform(get("/journal")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Анна Петрова")));
    }

    @Test
    void rollbackDiscardsOutboxEntry() {
        tx.executeWithoutResult(status -> {
            var student = new Student();
            student.setFullName("Отменённая запись");
            student.setBirthDate(LocalDate.of(1999, 1, 1));
            data.save(student);
            assertThat(pendingRollback()).isOne();
            status.setRollbackOnly();
        });
        assertThat(pendingRollback()).isZero();
        assertThat(db.queryForObject("select count(*) from change_log where details like '%Отменённая запись%'",
                Integer.class)).isZero();
    }

    private int pendingRollback() {
        return db.queryForObject("select count(*) from change_outbox where payload like '%Отменённая запись%'",
                Integer.class);
    }

    @Test
    void onlyPostedOrderSendsMailAndBothAffectedRowsAreLogged() throws Exception {
        mvc.perform(post("/records/order").contentType(APPLICATION_JSON).content("""
                {"number":"ТЕСТ-4","kind":"ADMIT","issuedOn":"2026-11-02","group":{"id":2}}
                """)).andExpect(status().isOk());
        mvc.perform(post("/api/orders/3/post")).andExpect(status().isOk());
        mvc.perform(post("/orders/3/post")).andExpect(status().isConflict());
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            assertThat(db.queryForList("""
                    select entity_type from change_log where entity_id=3 and operation='UPDATE'
                    and entity_type in ('EducationOrder','Enrollment')
                    """, String.class)).containsExactlyInAnyOrder("EducationOrder", "Enrollment");
            assertThat(db.queryForObject("select count(*) from sent_notifications", Integer.class)).isOne();
            assertThat(mailbox.getReceivedMessages()).hasSize(2);
        });
        var letter = mailbox.getReceivedMessages()[0];
        assertThat(letter.getSubject()).contains("03-з");
        assertThat(letter.getContent().toString()).contains("Зачисление");
        assertThat(letter.getAllRecipients()).extracting(Object::toString)
                .containsExactlyInAnyOrder("office@example.org", "admin@example.org");
        mvc.perform(get("/journal")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Проведён приказ № 03-з")));
    }

    private String studentEvent(long id) throws Exception {
        var event = new Change(UUID.randomUUID(), Instant.now(), Change.Operation.INSERT, Change.Entity.Student,
                id, json.createObjectNode().put("fullName", "Тест").put("birthDate", "2000-01-01"));
        return json.writeValueAsString(event);
    }

    @Test
    void invalidMessagesAreSkippedAndRedeliveryDoesNotDuplicateJournal() throws Exception {
        String payload = studentEvent(8000);
        String bytes = studentEvent(8001);
        jms.send(topic, session -> {
            var message = session.createBytesMessage();
            message.setJMSType(Change.TYPE);
            message.writeUTF(bytes);
            return message;
        });
        send("other", studentEvent(8002));
        send(Change.TYPE, "{");
        send(Change.TYPE, studentEvent(8003).replace("fullName", "unknown"));
        send(Change.TYPE, payload);
        send(Change.TYPE, payload);
        send(Change.TYPE, studentEvent(8004));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(db.queryForList("select entity_id from change_log where entity_id>=8000", Long.class))
                        .containsExactlyInAnyOrder(8000L, 8004L));
    }

    private void send(String type, String payload) {
        jms.send(topic, session -> {
            var message = session.createTextMessage(payload);
            message.setJMSType(type);
            return message;
        });
    }
}
