package com.uni.paylink.accounts.repository;

import com.uni.paylink.UserType;
import com.uni.paylink.accounts.entity.User;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence port of the accounts module (module-private, ADR-0001). */
public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByPhone(String phone);

    List<User> findAllByUserType(UserType userType);
}
