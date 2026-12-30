package com.watchtogether.user;

import com.watchtogether.domain.User;
import com.watchtogether.error.BadRequestException;
import com.watchtogether.error.ConflictException;
import com.watchtogether.error.NotFoundException;
import com.watchtogether.error.ServiceUnavailableException;
import com.watchtogether.movie.Genre;
import com.watchtogether.movie.Movie;
import com.watchtogether.movie.MovieCatalog;
import com.watchtogether.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Registration and taste profile. */
@Service
@Transactional
public class UserService {

    public static final String USERNAME_PATTERN = "^[A-Za-z0-9_]{3,20}$";
    public static final int MIN_PASSWORD = 6;
    /** In UTF-8 bytes: BCrypt ignores everything after them. */
    public static final int MAX_PASSWORD = 72;
    public static final int MAX_GENRES = 19;
    public static final int MAX_MOVIES = 100;

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final MovieCatalog catalog;

    public UserService(UserRepository users, PasswordEncoder encoder, MovieCatalog catalog) {
        this.users = users;
        this.encoder = encoder;
        this.catalog = catalog;
    }

    /** 400 on invalid username/password, 409 when the name is taken (case-insensitive). */
    public ProfileView register(String username, String password) {
        String name = username == null ? "" : username.trim();
        if (!name.matches(USERNAME_PATTERN)) {
            throw new BadRequestException("Username must be 3-20 characters: letters, digits or _");
        }
        if (password == null || password.length() < MIN_PASSWORD || password.length() > MAX_PASSWORD) {
            throw new BadRequestException("Password must be " + MIN_PASSWORD + "-" + MAX_PASSWORD + " characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD) {
            throw new BadRequestException("Password must be at most " + MAX_PASSWORD
                    + " bytes long; letters such as ş and emoji take 2-4 bytes each");
        }
        if (users.existsByUsernameIgnoreCase(name)) {
            throw new ConflictException("Username is already taken");
        }
        return view(users.save(new User(name, encoder.encode(password))));
    }

    @Transactional(readOnly = true)
    public ProfileView profile(long userId) {
        return view(user(userId));
    }

    /**
     * Replaces the user's taste. 400 on unknown genres, invalid movie ids or too many entries, 503 when new genres
     * cannot be checked because the catalog is down.
     */
    public ProfileView updateProfile(long userId, Set<Integer> genres, Set<Long> liked, Set<Long> watched) {
        User user = user(userId);
        Set<Integer> genreIds = genres == null ? Set.of() : genres;
        Set<Long> likedIds = liked == null ? Set.of() : liked;
        Set<Long> watchedIds = watched == null ? Set.of() : watched;

        if (genreIds.size() > MAX_GENRES) {
            throw new BadRequestException("Unknown genre");
        }
        // Saved genres were checked before, so they need no catalog.
        if (!user.getFavoriteGenres().containsAll(genreIds)) {
            validateGenres(genreIds);
        }
        validateMovies(likedIds);
        validateMovies(watchedIds);

        user.updateTaste(genreIds, likedIds, watchedIds);
        return view(users.save(user));
    }

    private void validateGenres(Set<Integer> ids) {
        Set<Integer> known = catalog.genres().stream().map(Genre::id).collect(Collectors.toSet());
        if (known.isEmpty()) {
            throw new ServiceUnavailableException("Genres cannot be checked right now, try again later");
        }
        if (!known.containsAll(ids)) {
            throw new BadRequestException("Unknown genre");
        }
    }

    private static void validateMovies(Collection<Long> ids) {
        if (ids.size() > MAX_MOVIES) {
            throw new BadRequestException("At most " + MAX_MOVIES + " movies are allowed");
        }
        if (ids.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new BadRequestException("Invalid movie id");
        }
    }

    private User user(long userId) {
        return users.findById(userId).orElseThrow(() -> new NotFoundException("User not found"));
    }

    private ProfileView view(User user) {
        return new ProfileView(user.getId(), user.getUsername(), Set.copyOf(user.getFavoriteGenres()),
                movies(user.getLikedMovies()), movies(user.getWatchedMovies()));
    }

    private List<Movie> movies(Collection<Long> ids) {
        return ids.stream().sorted().map(id -> catalog.findById(id).orElseGet(() -> placeholder(id))).toList();
    }

    /** Clients send the profile back as a whole, so a movie that is left out would be deleted. */
    private static Movie placeholder(long id) {
        return new Movie(id, "Film #" + id, "", null, null, List.of(), 0);
    }
}
