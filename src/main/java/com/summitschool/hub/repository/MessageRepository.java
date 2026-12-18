package com.summitschool.hub.repository;

import com.summitschool.hub.entity.Message;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface MessageRepository extends JpaRepository<Message, UUID> {
    List<Message> findAllByOrderBySentAtDesc();
}
