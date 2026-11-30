/**
 * Immutable records and keys that cross the storage boundary: one type per table row or lookup key.
 *
 * <p>These types carry no SQL and no JDBI dependency, so callers can use them without pulling the
 * implementation into their own package graph.
 */
package io.github.devpulse.storage.model;
