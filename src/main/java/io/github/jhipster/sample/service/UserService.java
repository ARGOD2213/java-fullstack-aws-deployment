package io.github.jhipster.sample.service;

import io.github.jhipster.sample.config.Constants;
import io.github.jhipster.sample.domain.Authority;
import io.github.jhipster.sample.domain.User;
import io.github.jhipster.sample.repository.AuthorityRepository;
import io.github.jhipster.sample.repository.UserRepository;
import io.github.jhipster.sample.security.AuthoritiesConstants;
import io.github.jhipster.sample.security.SecurityUtils;
import io.github.jhipster.sample.service.dto.AdminUserDTO;
import io.github.jhipster.sample.service.dto.UserDTO;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.CacheManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.jhipster.security.RandomUtil;

/**
 * Service class for managing users: registration, activation, password reset, profile changes and admin user management.
 *
 * <p>Every public method runs in one database transaction (class level {@link Transactional}). Users are changed by
 * modifying the loaded entity; Hibernate writes the change to the {@code jhi_user} table when the transaction commits.
 *
 * <p>{@link UserRepository#findOneWithAuthoritiesByLogin} and {@link UserRepository#findOneWithAuthoritiesByEmailIgnoreCase}
 * are cached (Spring cache on top of Ehcache); they are used at login time. That is why every method that changes a user
 * calls {@link #clearUserCaches(User)}: otherwise the next login could still see the old password or the old "activated"
 * flag from the cache.
 */
@Service
@Transactional
public class UserService {

    private static final Logger LOG = LoggerFactory.getLogger(UserService.class);

    private final UserRepository userRepository;

    private final PasswordEncoder passwordEncoder;

    private final AuthorityRepository authorityRepository;

    private final CacheManager cacheManager;

    public UserService(
        UserRepository userRepository,
        PasswordEncoder passwordEncoder,
        AuthorityRepository authorityRepository,
        CacheManager cacheManager
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.authorityRepository = authorityRepository;
        this.cacheManager = cacheManager;
    }

    /**
     * Activates the user who registered with this activation key (the key was sent by e-mail).
     *
     * @param key the activation key.
     * @return the activated user, or empty if no user has this key.
     */
    public Optional<User> activateRegistration(String key) {
        LOG.debug("Activating user for activation key {}", key);
        Optional<User> user = userRepository.findOneByActivationKey(key);
        if (user.isEmpty()) {
            return Optional.empty();
        }
        User userToActivate = user.orElseThrow();
        userToActivate.setActivated(true);
        // The key is single use: clearing it means the same link cannot be used again.
        userToActivate.setActivationKey(null);
        this.clearUserCaches(userToActivate);
        LOG.debug("Activated user: {}", userToActivate);
        return Optional.of(userToActivate);
    }

    /**
     * Sets a new password for the user who owns this reset key. The key is only valid for one day.
     *
     * @param newPassword the new password in clear text (it is hashed with BCrypt before it is stored).
     * @param key the reset key sent by e-mail.
     * @return the user, or empty if the key is unknown or older than one day.
     */
    public Optional<User> completePasswordReset(String newPassword, String key) {
        LOG.debug("Reset user password for reset key {}", key);
        Optional<User> user = userRepository.findOneByResetKey(key);
        if (user.isEmpty()) {
            return Optional.empty();
        }
        User userToUpdate = user.orElseThrow();
        Instant oneDayAgo = Instant.now().minus(1, ChronoUnit.DAYS);
        if (!userToUpdate.getResetDate().isAfter(oneDayAgo)) {
            return Optional.empty();
        }
        userToUpdate.setPassword(passwordEncoder.encode(newPassword));
        // The key is single use.
        userToUpdate.setResetKey(null);
        userToUpdate.setResetDate(null);
        this.clearUserCaches(userToUpdate);
        return Optional.of(userToUpdate);
    }

    /**
     * Creates a password reset key for the activated user with this e-mail address.
     *
     * @param mail the e-mail address.
     * @return the user (to send the e-mail to), or empty if no activated user has this address.
     */
    public Optional<User> requestPasswordReset(String mail) {
        Optional<User> user = userRepository.findOneByEmailIgnoreCase(mail);
        if (user.isEmpty() || !user.orElseThrow().isActivated()) {
            return Optional.empty();
        }
        User userToUpdate = user.orElseThrow();
        userToUpdate.setResetKey(RandomUtil.generateResetKey());
        userToUpdate.setResetDate(Instant.now());
        this.clearUserCaches(userToUpdate);
        return Optional.of(userToUpdate);
    }

    /**
     * Registers a new user (self sign-up). The user starts as not activated and gets an activation key.
     *
     * <p>Duplicate protection: the login and e-mail are checked here first, so the caller gets a clear error. If another
     * user with the same login or e-mail exists but never activated their account, that old registration is deleted and
     * the name can be reused. The unique constraints {@code ux_user_login} and {@code ux_user_email} on the
     * {@code jhi_user} table are the final guard if two sign-ups with the same login arrive at the same moment.
     *
     * @param userDTO the user details.
     * @param password the password in clear text (it is hashed with BCrypt before it is stored).
     * @return the new user.
     * @throws UsernameAlreadyUsedException if an activated user already has this login.
     * @throws EmailAlreadyUsedException if an activated user already has this e-mail.
     */
    public User registerUser(AdminUserDTO userDTO, String password) {
        Optional<User> userWithSameLogin = userRepository.findOneByLogin(userDTO.getLogin().toLowerCase());
        if (userWithSameLogin.isPresent()) {
            boolean removed = removeNonActivatedUser(userWithSameLogin.orElseThrow());
            if (!removed) {
                throw new UsernameAlreadyUsedException();
            }
        }
        Optional<User> userWithSameEmail = userRepository.findOneByEmailIgnoreCase(userDTO.getEmail());
        if (userWithSameEmail.isPresent()) {
            boolean removed = removeNonActivatedUser(userWithSameEmail.orElseThrow());
            if (!removed) {
                throw new EmailAlreadyUsedException();
            }
        }

        User newUser = new User();
        String encryptedPassword = passwordEncoder.encode(password);
        newUser.setLogin(userDTO.getLogin().toLowerCase());
        newUser.setPassword(encryptedPassword);
        newUser.setFirstName(userDTO.getFirstName());
        newUser.setLastName(userDTO.getLastName());
        if (userDTO.getEmail() != null) {
            newUser.setEmail(userDTO.getEmail().toLowerCase());
        }
        newUser.setImageUrl(userDTO.getImageUrl());
        newUser.setLangKey(userDTO.getLangKey());
        // A new user cannot log in until they click the activation link sent by e-mail.
        newUser.setActivated(false);
        newUser.setActivationKey(RandomUtil.generateActivationKey());
        // Self sign-up always gives ROLE_USER, never ROLE_ADMIN.
        Set<Authority> authorities = new HashSet<>();
        Optional<Authority> userAuthority = authorityRepository.findById(AuthoritiesConstants.USER);
        if (userAuthority.isPresent()) {
            authorities.add(userAuthority.orElseThrow());
        }
        newUser.setAuthorities(authorities);
        userRepository.save(newUser);
        this.clearUserCaches(newUser);
        LOG.debug("Created Information for User: {}", newUser);
        return newUser;
    }

    /**
     * Deletes the user if they never activated their account.
     *
     * @return {@code true} if the user was deleted, {@code false} if they are activated (and were kept).
     */
    private boolean removeNonActivatedUser(User existingUser) {
        if (existingUser.isActivated()) {
            return false;
        }
        userRepository.delete(existingUser);
        // Flush now so the DELETE reaches the database before the INSERT of the new user; otherwise the INSERT could hit
        // the unique constraint on login or e-mail.
        userRepository.flush();
        this.clearUserCaches(existingUser);
        return true;
    }

    /**
     * Creates a user from the admin screen. The user is activated straight away and gets a random password plus a reset
     * key, so they choose their own password through the e-mail they receive.
     *
     * @param userDTO the user details, including the authorities (roles) chosen by the admin.
     * @return the new user.
     */
    public User createUser(AdminUserDTO userDTO) {
        User user = new User();
        user.setLogin(userDTO.getLogin().toLowerCase());
        user.setFirstName(userDTO.getFirstName());
        user.setLastName(userDTO.getLastName());
        if (userDTO.getEmail() != null) {
            user.setEmail(userDTO.getEmail().toLowerCase());
        }
        user.setImageUrl(userDTO.getImageUrl());
        if (userDTO.getLangKey() == null) {
            user.setLangKey(Constants.DEFAULT_LANGUAGE);
        } else {
            user.setLangKey(userDTO.getLangKey());
        }
        String encryptedPassword = passwordEncoder.encode(RandomUtil.generatePassword());
        user.setPassword(encryptedPassword);
        user.setResetKey(RandomUtil.generateResetKey());
        user.setResetDate(Instant.now());
        user.setActivated(true);
        if (userDTO.getAuthorities() != null) {
            user.setAuthorities(findAuthoritiesByName(userDTO.getAuthorities()));
        }
        userRepository.save(user);
        this.clearUserCaches(user);
        LOG.debug("Created Information for User: {}", user);
        return user;
    }

    /**
     * Update all information for a specific user, and return the modified user.
     *
     * @param userDTO user to update.
     * @return updated user, or empty if no user has this id.
     */
    public Optional<AdminUserDTO> updateUser(AdminUserDTO userDTO) {
        Optional<User> existingUser = userRepository.findById(userDTO.getId());
        if (existingUser.isEmpty()) {
            return Optional.empty();
        }
        User user = existingUser.orElseThrow();
        // Evict with the old login and e-mail before they change, and again with the new ones after.
        this.clearUserCaches(user);
        user.setLogin(userDTO.getLogin().toLowerCase());
        user.setFirstName(userDTO.getFirstName());
        user.setLastName(userDTO.getLastName());
        if (userDTO.getEmail() != null) {
            user.setEmail(userDTO.getEmail().toLowerCase());
        }
        user.setImageUrl(userDTO.getImageUrl());
        user.setActivated(userDTO.isActivated());
        user.setLangKey(userDTO.getLangKey());
        // Change the existing set instead of replacing it, so Hibernate updates the jhi_user_authority rows in place.
        Set<Authority> managedAuthorities = user.getAuthorities();
        managedAuthorities.clear();
        managedAuthorities.addAll(findAuthoritiesByName(userDTO.getAuthorities()));
        userRepository.save(user);
        this.clearUserCaches(user);
        LOG.debug("Changed Information for User: {}", user);
        return Optional.of(new AdminUserDTO(user));
    }

    /**
     * Deletes the user with this login. Does nothing if there is no such user.
     *
     * @param login the login of the user to delete.
     */
    public void deleteUser(String login) {
        Optional<User> user = userRepository.findOneByLogin(login);
        if (user.isPresent()) {
            userRepository.delete(user.orElseThrow());
            this.clearUserCaches(user.orElseThrow());
            LOG.debug("Deleted User: {}", user.orElseThrow());
        }
    }

    /**
     * Update basic information (first name, last name, email, language) for the current user.
     *
     * @param firstName first name of user.
     * @param lastName  last name of user.
     * @param email     email id of user.
     * @param langKey   language key.
     * @param imageUrl  image URL of user.
     */
    public void updateUser(String firstName, String lastName, String email, String langKey, String imageUrl) {
        Optional<User> currentUser = findCurrentUser();
        if (currentUser.isEmpty()) {
            return;
        }
        User user = currentUser.orElseThrow();
        user.setFirstName(firstName);
        user.setLastName(lastName);
        if (email != null) {
            user.setEmail(email.toLowerCase());
        }
        user.setLangKey(langKey);
        user.setImageUrl(imageUrl);
        userRepository.save(user);
        this.clearUserCaches(user);
        LOG.debug("Changed Information for User: {}", user);
    }

    /**
     * Changes the password of the current user after checking their current password.
     *
     * @param currentClearTextPassword the current password, as typed by the user.
     * @param newPassword the new password.
     * @throws InvalidPasswordException if the current password is wrong.
     */
    @Transactional
    public void changePassword(String currentClearTextPassword, String newPassword) {
        Optional<User> currentUser = findCurrentUser();
        if (currentUser.isEmpty()) {
            return;
        }
        User user = currentUser.orElseThrow();
        // BCrypt hashes are salted, so the typed password is checked with matches(), never by comparing two hashes.
        if (!passwordEncoder.matches(currentClearTextPassword, user.getPassword())) {
            throw new InvalidPasswordException();
        }
        user.setPassword(passwordEncoder.encode(newPassword));
        this.clearUserCaches(user);
        LOG.debug("Changed password for User: {}", user);
    }

    @Transactional(readOnly = true)
    public Page<AdminUserDTO> getAllManagedUsers(Pageable pageable) {
        return userRepository.findAll(pageable).map(AdminUserDTO::new);
    }

    @Transactional(readOnly = true)
    public Page<UserDTO> getAllPublicUsers(Pageable pageable) {
        return userRepository.findAllByIdNotNullAndActivatedIsTrue(pageable).map(UserDTO::new);
    }

    @Transactional(readOnly = true)
    public Optional<User> getUserWithAuthoritiesByLogin(String login) {
        return userRepository.findOneWithAuthoritiesByLogin(login);
    }

    @Transactional(readOnly = true)
    public Optional<User> getUserWithAuthorities() {
        Optional<String> currentLogin = SecurityUtils.getCurrentUserLogin();
        if (currentLogin.isEmpty()) {
            return Optional.empty();
        }
        return userRepository.findOneWithAuthoritiesByLogin(currentLogin.orElseThrow());
    }

    /**
     * Not activated users should be automatically deleted after 3 days.
     * <p>
     * This is scheduled to get fired every day, at 01:00 (am).
     */
    @Scheduled(cron = "0 0 1 * * ?")
    public void removeNotActivatedUsers() {
        Instant threeDaysAgo = Instant.now().minus(3, ChronoUnit.DAYS);
        List<User> oldUsers = userRepository.findAllByActivatedIsFalseAndActivationKeyIsNotNullAndCreatedDateBefore(threeDaysAgo);
        for (User user : oldUsers) {
            LOG.debug("Deleting not activated user {}", user.getLogin());
            userRepository.delete(user);
            this.clearUserCaches(user);
        }
    }

    /**
     * Gets a list of all the authorities.
     * @return a list of all the authorities.
     */
    @Transactional(readOnly = true)
    public List<String> getAuthorities() {
        List<String> authorityNames = new ArrayList<>();
        for (Authority authority : authorityRepository.findAll()) {
            authorityNames.add(authority.getName());
        }
        return authorityNames;
    }

    /** Loads the logged-in user from the database, or empty if nobody is logged in. */
    private Optional<User> findCurrentUser() {
        Optional<String> currentLogin = SecurityUtils.getCurrentUserLogin();
        if (currentLogin.isEmpty()) {
            return Optional.empty();
        }
        return userRepository.findOneByLogin(currentLogin.orElseThrow());
    }

    /** Turns role names such as "ROLE_ADMIN" into Authority entities. Unknown names are skipped. */
    private Set<Authority> findAuthoritiesByName(Set<String> authorityNames) {
        Set<Authority> authorities = new HashSet<>();
        for (String authorityName : authorityNames) {
            Optional<Authority> authority = authorityRepository.findById(authorityName);
            if (authority.isPresent()) {
                authorities.add(authority.orElseThrow());
            }
        }
        return authorities;
    }

    /**
     * Removes the user from the "usersByLogin" and "usersByEmail" caches so the next read goes to the database and sees
     * the change.
     */
    private void clearUserCaches(User user) {
        Objects.requireNonNull(cacheManager.getCache(UserRepository.USERS_BY_LOGIN_CACHE)).evictIfPresent(user.getLogin());
        if (user.getEmail() != null) {
            Objects.requireNonNull(cacheManager.getCache(UserRepository.USERS_BY_EMAIL_CACHE)).evictIfPresent(user.getEmail());
        }
    }
}
