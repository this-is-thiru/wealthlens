package com.thiru.wealthlens.shared.settings;

/**
 * The business zone (D-958): the zone a front end shows the app's UTC times in.
 *
 * @param zone an IANA zone id, e.g. {@code Asia/Kolkata}
 */
public record TimeZoneResponse(String zone) {
}
