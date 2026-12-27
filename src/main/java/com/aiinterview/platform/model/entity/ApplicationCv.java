package com.aiinterview.platform.model.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "application_cvs")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApplicationCv {
    @Id
    @Column(name = "application_id")
    private Long applicationId;

    @Column(name = "content_type", nullable = false, length = 32)
    private String contentType;

    @Lob
    @Column(name = "content", nullable = false, columnDefinition = "LONGBLOB")
    private byte[] content;
}
