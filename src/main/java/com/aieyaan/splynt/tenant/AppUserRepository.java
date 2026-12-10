package com.aieyaan.splynt.tenant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.OffsetDateTime;
import java.util.Optional;

public interface AppUserRepository
        extends JpaRepository<AppUser, Long> {

    Optional<AppUser> findByEmailIgnoreCase(String email);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select u from AppUser u where u.id = :id")
    Optional<AppUser> findLockedById(Long id);

    @Modifying
    @Query("""
            update AppUser u set u.lastLoginAt = :now, u.updatedAt = :now
            where u.id = :id and u.enabled = true and u.credentialVersion = :credentialVersion
            """)
    int recordLoginIfCredentialsAreCurrent(Long id, long credentialVersion, OffsetDateTime now);

    boolean existsByEmailIgnoreCase(String email);
}
