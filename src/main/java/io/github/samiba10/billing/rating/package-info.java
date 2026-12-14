/**
 * The pricing engine: a pure function from plan versions, segments and usage totals to priced lines.
 * No I/O, no Spring beans, no clock. Callers pass everything in.
 */
package io.github.samiba10.billing.rating;
