package dev.aiwolfie.alpineterm;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class InstallMeter {
    // curl can emit bare percentages before the first progress bar segment appears.
    private static final Pattern LINE=Pattern.compile("^[#O=\\-\\s]*(\\d{1,3}(?:\\.\\d+)?)%$");

    static int percent(String line) {
        Matcher match=LINE.matcher(line);
        if(!match.matches()) return -1;
        float value=Float.parseFloat(match.group(1));
        return value>100 ? -1 : (int)value;
    }
}
