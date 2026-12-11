package com.example.toolschallenge.infrastructure.persistence;

import com.example.toolschallenge.domain.model.OutboxEvent;
import com.example.toolschallenge.domain.model.OutboxStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, String> {

    List<OutboxEvent> findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus status);
}
