package com.learn.backend.config;

import com.learn.backend.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Data migration, run at every startup and safe to repeat: sets users.premium_granted for the owner's account plus
 * any emails in PREMIUM_GRANTED_EMAILS (comma-separated: testers, partners). It only ever grants; to take premium
 * away, set premium_granted = false in the database (and remove the email from the list, or it comes back).
 * An email with no account yet is skipped; it is granted on the first startup after that account exists.
 */
@Component
@Order(2)
public class PremiumGrants implements ApplicationRunner {

    public static final String OWNER_EMAIL = "mauriciousfrimpong@gmail.com";

    private static final Logger log = LoggerFactory.getLogger(PremiumGrants.class);

    private final UserRepository userRepository;
    private final TransactionTemplate tx;
    private final String extraEmails;

    public PremiumGrants(UserRepository userRepository, TransactionTemplate tx,
                         @Value("${premium.granted-emails:}") String extraEmails) {
        this.userRepository = userRepository;
        this.tx = tx;
        this.extraEmails = extraEmails;
    }

    @Override
    public void run(ApplicationArguments args) {
        Set<String> emails = new LinkedHashSet<>();
        emails.add(OWNER_EMAIL);
        for (String e : extraEmails.split(",")) {
            if (!e.isBlank()) {
                emails.add(e.trim().toLowerCase());
            }
        }
        for (String email : emails) {
            Integer changed = tx.execute(status -> userRepository.grantPremiumByEmail(email));
            if (changed != null && changed > 0) {
                log.info("Granted premium to {}", email);
            }
        }
    }
}
