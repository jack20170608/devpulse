/**
 * One DAO per table plus the generic CRUD base they share.
 *
 * <p>SQL that filters, orders or pages stays in the store where it is visible; a DAO owns only the
 * whole-row operations of its table.
 */
package io.github.devpulse.storage.jdbi.dao;
