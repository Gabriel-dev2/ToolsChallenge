package com.example.toolschallenge.infrastructure.persistence;

import com.example.toolschallenge.domain.model.ProcessedEvent;
import com.example.toolschallenge.domain.model.ProcessedEventId;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProcessedEventRepository extends JpaRepository<ProcessedEvent, ProcessedEventId> {
}
