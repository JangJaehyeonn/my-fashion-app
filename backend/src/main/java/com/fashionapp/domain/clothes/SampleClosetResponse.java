package com.fashionapp.domain.clothes;

/**
 * FR-32 sample closet result.
 *
 * @param created     true when this request created the samples (false = they already existed, nothing changed)
 * @param sampleCount sample pieces the user has after the request
 * @param removed     sample pieces deleted by this request (0 for create)
 */
public record SampleClosetResponse(boolean created, int sampleCount, int removed) {
}
