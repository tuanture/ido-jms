package ru.ido.model;

import jakarta.persistence.*;
import ru.ido.messaging.ChangeListener;

@MappedSuperclass
@EntityListeners(ChangeListener.class)
public abstract class BaseEntity implements java.io.Serializable {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
}
