package com.roucoux.cairn.adapter.persistence.repository;

import com.roucoux.cairn.adapter.persistence.entity.AlertStateEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AlertStateJpaRepository extends JpaRepository<AlertStateEntity, Short> {}
