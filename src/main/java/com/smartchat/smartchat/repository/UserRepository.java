package com.smartchat.smartchat.repository;

import com.smartchat.smartchat.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);
    Optional<User> findByUsername(String username);
    boolean existsByEmail(String email);
    boolean existsByUsername(String username);
    List<User> findByEmailIn(Collection<String> emails);

    List<User> findTop11ByUsernameContainingIgnoreCaseOrderByUsernameAsc(String fragment);
}