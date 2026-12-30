package io.github.sidussoftware.siduscontrol.activity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

@Entity
@Table(name = "activities")
class Activity {

  @Id
  @GeneratedValue
  @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
  private UUID id;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private ActivityType type;

  private String detail;

  private String ip;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected Activity() {}

  Activity(ActivityType type, String detail, String ip, Instant now) {
    this.type = type;
    this.detail = detail;
    this.ip = ip;
    this.createdAt = now;
    this.updatedAt = now;
  }

  ActivityType getType() {
    return type;
  }

  String getDetail() {
    return detail;
  }

  String getIp() {
    return ip;
  }

  Instant getCreatedAt() {
    return createdAt;
  }
}
