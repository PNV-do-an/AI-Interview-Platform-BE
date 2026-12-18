package com.aiinterview.platform.model.repository;

import com.aiinterview.platform.model.entity.UserOauthLink;
import com.aiinterview.platform.model.enums.OauthProvider;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserOauthLinkRepository extends JpaRepository<UserOauthLink, Long> {

    Optional<UserOauthLink> findByUserIdAndProvider(Long userId, OauthProvider provider);

    Optional<UserOauthLink> findByProviderAndProviderUserId(OauthProvider provider, String providerUserId);

    List<UserOauthLink> findByUserIdOrderByLinkedAtAsc(Long userId);
}
