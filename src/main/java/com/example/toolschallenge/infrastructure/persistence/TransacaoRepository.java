package com.example.toolschallenge.infrastructure.persistence;

import com.example.toolschallenge.domain.model.Transacao;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TransacaoRepository extends JpaRepository<Transacao, String> {

    List<Transacao> findAllByOrderByCreatedAtDesc();
}
