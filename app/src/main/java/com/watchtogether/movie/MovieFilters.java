package com.watchtogether.movie;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.Collections;
import java.util.Set;

public record MovieFilters(
        Set<Integer> genreIds,
        @Min(value = 1900, message = "Başlangıç yılı en az 1900 olabilir.")
        @Max(value = 2100, message = "Başlangıç yılı en fazla 2100 olabilir.") Integer yearFrom,
        @Min(value = 1900, message = "Bitiş yılı en az 1900 olabilir.")
        @Max(value = 2100, message = "Bitiş yılı en fazla 2100 olabilir.") Integer yearTo,
        @Min(value = 40, message = "Süre sınırı en az 40 dakika olabilir.")
        @Max(value = 400, message = "Süre sınırı en fazla 400 dakika olabilir.") Integer maxRuntime,
        Set<Integer> providerIds) {

    public static final MovieFilters NONE = new MovieFilters(null, null, null, null, null);

    public MovieFilters {
        genreIds = genreIds == null ? Set.of() : Set.copyOf(genreIds);
        providerIds = providerIds == null ? Set.of() : Set.copyOf(providerIds);
    }

    @AssertTrue(message = "Başlangıç yılı bitiş yılından büyük olamaz.")
    @JsonIgnore
    public boolean isYearRangeOrdered() {
        return yearFrom == null || yearTo == null || yearFrom <= yearTo;
    }

    /** A movie with unknown year or runtime does not satisfy a filter on that field. */
    public boolean matches(Movie movie) {
        return (genreIds.isEmpty() || !Collections.disjoint(genreIds, movie.genreIds()))
                && (yearFrom == null || movie.year() != null && movie.year() >= yearFrom)
                && (yearTo == null || movie.year() != null && movie.year() <= yearTo)
                && (maxRuntime == null || movie.runtime() != null && movie.runtime() <= maxRuntime)
                && (providerIds.isEmpty() || !Collections.disjoint(providerIds, movie.providerIds()));
    }
}
