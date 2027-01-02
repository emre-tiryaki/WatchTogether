package com.watchtogether.user;

import com.watchtogether.movie.Movie;

import java.util.List;
import java.util.Set;

public record ProfileView(long id, String username, Set<Integer> genres, List<Movie> liked, List<Movie> watched) {
}
