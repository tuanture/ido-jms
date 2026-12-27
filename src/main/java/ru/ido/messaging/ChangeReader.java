package ru.ido.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.TextMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class ChangeReader {
    private static final Logger log = LoggerFactory.getLogger(ChangeReader.class);
    private final ObjectReader reader;

    public ChangeReader(ObjectMapper mapper) {
        reader = mapper.readerFor(Change.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS);
    }

    public Optional<Change> read(Message message) throws JMSException {
        if (message instanceof TextMessage text && Change.TYPE.equals(message.getJMSType())
                && text.getText() != null) {
            try {
                var event = reader.<Change>readValue(text.getText());
                if (event != null) return Optional.of(event);
            } catch (JsonProcessingException ignored) {
            }
        }
        log.warn("Отклонено некорректное сообщение JMS {}", message.getJMSMessageID());
        return Optional.empty();
    }
}
