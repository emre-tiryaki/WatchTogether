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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class UserServiceTest {

    private final UserRepository users = mock(UserRepository.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final MovieCatalog catalog = mock(MovieCatalog.class);
    private final UserService service = new UserService(users, encoder, catalog);

    @BeforeEach
    void setUp() {
        when(encoder.encode(anyString())).thenAnswer(inv -> "enc:" + inv.getArgument(0));
        when(users.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            if (u.getId() == null) {
                u.setId(1L);
            }
            return u;
        });
        when(catalog.genres()).thenReturn(List.of(new Genre(28, "Aksiyon"), new Genre(35, "Komedi")));
        when(catalog.findById(anyLong())).thenAnswer(inv -> {
            long id = inv.getArgument(0);
            return id >= 1000 ? Optional.empty()
                    : Optional.of(new Movie(id, "Movie " + id, "", null, 2000, List.of(28), 7));
        });
    }

    private User existing() {
        User u = new User("alice", "enc:secret");
        u.setId(1L);
        when(users.findById(1L)).thenReturn(Optional.of(u));
        return u;
    }

    @Test
    void registersWithEncodedPassword() {
        ProfileView view = service.register("  Alice_1 ", "secret1");

        verify(users).save(argThat(u -> u.getUsername().equals("Alice_1") && u.getPasswordHash().equals("enc:secret1")));
        assertThat(view.username()).isEqualTo("Alice_1");
        assertThat(view.id()).isEqualTo(1L);
        assertThat(view.genres()).isEmpty();
        assertThat(view.liked()).isEmpty();
        assertThat(view.watched()).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"ab", "abcdefghijklmnopqrstu", "al ice", "ali-ce", "<b>hi</b>", "çağrı", "a'; drop--"})
    void rejectsInvalidUsernames(String username) {
        assertThatThrownBy(() -> service.register(username, "secret1")).isInstanceOf(BadRequestException.class);
        verify(users, never()).save(any());
    }

    @Test
    void rejectsInvalidPasswords() {
        assertThatThrownBy(() -> service.register("alice", null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.register("alice", "12345")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.register("alice", "x".repeat(UserService.MAX_PASSWORD + 1)))
                .isInstanceOf(BadRequestException.class);
        verify(users, never()).save(any());
    }

    @Test
    void acceptsPasswordLengthBoundaries() {
        service.register("alice", "x".repeat(UserService.MIN_PASSWORD));
        service.register("bob", "x".repeat(UserService.MAX_PASSWORD));

        verify(users, times(2)).save(any());
    }

    @Test
    void passwordLimitCountsUtf8Bytes() {
        service.register("alice", "ş".repeat(36)); // 72 bytes

        for (String tooLong : List.of("ş".repeat(36) + "x", "😀".repeat(18) + "x")) {
            assertThatThrownBy(() -> service.register("bob", tooLong))
                    .isInstanceOf(BadRequestException.class).hasMessageContaining("72 bytes");
        }
        verify(users, times(1)).save(any());
    }

    @Test
    void rejectsTakenUsernameIgnoringCase() {
        when(users.existsByUsernameIgnoreCase("ALICE")).thenReturn(true);

        assertThatThrownBy(() -> service.register("ALICE", "secret1")).isInstanceOf(ConflictException.class);
    }

    @Test
    void profileKeepsMoviesTheCatalogCannotResolve() {
        User u = existing();
        u.updateTaste(Set.of(28), Set.of(5L, 1001L), Set.of(7L));

        ProfileView view = service.profile(1L);

        assertThat(view.username()).isEqualTo("alice");
        assertThat(view.genres()).containsExactly(28);
        assertThat(view.liked()).containsExactly(new Movie(5, "Movie 5", "", null, 2000, List.of(28), 7),
                new Movie(1001, "Film #1001", "", null, null, List.of(), 0));
        assertThat(view.watched()).extracting(Movie::id).containsExactly(7L);
    }

    @Test
    void profileOfUnknownUserIsNotFound() {
        assertThatThrownBy(() -> service.profile(42L)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void updateReplacesTaste() {
        User u = existing();
        u.updateTaste(Set.of(35), Set.of(1L), Set.of(2L));

        ProfileView view = service.updateProfile(1L, Set.of(28), Set.of(3L, 4L), Set.of());

        assertThat(u.getFavoriteGenres()).containsExactly(28);
        assertThat(u.getLikedMovies()).containsExactlyInAnyOrder(3L, 4L);
        assertThat(u.getWatchedMovies()).isEmpty();
        assertThat(view.liked()).extracting(Movie::id).containsExactly(3L, 4L);
        verify(users).save(u);
    }

    /** Clients send the lists of the profile back, so a missing movie would be deleted. */
    @Test
    void sendingTheProfileBackDuringAnOutageLosesNothing() {
        User u = existing();
        u.updateTaste(Set.of(28), Set.of(3L, 4L), Set.of(5L));
        when(catalog.findById(anyLong())).thenReturn(Optional.empty());
        ProfileView read = service.profile(1L);

        ProfileView saved = service.updateProfile(1L, read.genres(), ids(read.liked()), ids(read.watched()));

        assertThat(u.getLikedMovies()).containsExactlyInAnyOrder(3L, 4L);
        assertThat(u.getWatchedMovies()).containsExactly(5L);
        assertThat(saved).isEqualTo(read);
    }

    private static Set<Long> ids(List<Movie> movies) {
        return movies.stream().map(Movie::id).collect(Collectors.toSet());
    }

    @Test
    void updateTreatsNullAsEmpty() {
        User u = existing();
        u.updateTaste(Set.of(35), Set.of(1L), Set.of(2L));

        service.updateProfile(1L, null, null, null);

        assertThat(u.getFavoriteGenres()).isEmpty();
        assertThat(u.getLikedMovies()).isEmpty();
        assertThat(u.getWatchedMovies()).isEmpty();
    }

    @Test
    void updateRejectsUnknownGenre() {
        existing();

        assertThatThrownBy(() -> service.updateProfile(1L, Set.of(28, 99999), Set.of(), Set.of()))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void newGenresAreUnavailableWhileTheGenreListIsMissing() {
        existing();
        when(catalog.genres()).thenReturn(List.of());

        assertThatThrownBy(() -> service.updateProfile(1L, Set.of(28), Set.of(), Set.of()))
                .isInstanceOf(ServiceUnavailableException.class);
        verify(users, never()).save(any());
    }

    @Test
    void savedGenresAndMoviesCanBeUpdatedWhileTheGenreListIsMissing() {
        User u = existing();
        u.updateTaste(Set.of(28, 35), Set.of(), Set.of());
        when(catalog.genres()).thenReturn(List.of());

        service.updateProfile(1L, Set.of(28), Set.of(3L), Set.of());
        assertThat(u.getFavoriteGenres()).containsExactly(28);
        assertThat(u.getLikedMovies()).containsExactly(3L);

        service.updateProfile(1L, Set.of(), Set.of(3L), Set.of(4L));
        assertThat(u.getFavoriteGenres()).isEmpty();
        assertThat(u.getWatchedMovies()).containsExactly(4L);
    }

    @Test
    void updateRejectsInvalidMovieIds() {
        existing();
        Set<Long> withZero = new HashSet<>(Set.of(1L, 0L));

        assertThatThrownBy(() -> service.updateProfile(1L, Set.of(), withZero, Set.of()))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.updateProfile(1L, Set.of(), Set.of(), Set.of(-5L)))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void updateRejectsTooManyMovies() {
        existing();
        Set<Long> many = LongStream.rangeClosed(1, UserService.MAX_MOVIES + 1).boxed().collect(Collectors.toSet());

        assertThatThrownBy(() -> service.updateProfile(1L, Set.of(), many, Set.of()))
                .isInstanceOf(BadRequestException.class);
        verify(users, never()).save(any());
    }

    @Test
    void updateOfUnknownUserIsNotFound() {
        assertThatThrownBy(() -> service.updateProfile(42L, Set.of(), Set.of(), Set.of()))
                .isInstanceOf(NotFoundException.class);
    }
}
