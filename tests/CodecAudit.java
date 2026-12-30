import io.github.cjcxj.openbudscontrol.ProtocolCodec;
import io.github.cjcxj.openbudscontrol.ProtocolParser;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Scratch audit harness. Dumps encoder output and parser results for check.py. */
public class CodecAudit {
    private static String hex(byte[] b) {
        return b == null ? "NULL" : ProtocolCodec.toHex(b).replace(" ", "");
    }

    private static void emit(List<String> lines, String profile, String label, byte[] f) {
        lines.add("CODEC|" + profile + "|" + label + "|" + hex(f));
    }

    private static byte[] hexToBytes(String s) {
        s = s.replace(" ", "").trim();
        if (s.isEmpty()) return new byte[0];
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }

    private static String bool(Boolean b) {
        return b == null ? "null" : b.toString();
    }

    public static void main(String[] args) throws Exception {
        List<String> lines = new ArrayList<>();
        for (ProtocolCodec.Profile p : ProtocolCodec.Profile.values()) {
            String pn = p.name();
            emit(lines, pn, "getInfo", new ProtocolCodec(p).getInfo());
            emit(lines, pn, "getBattery", new ProtocolCodec(p).getBattery());
            emit(lines, pn, "getVersion", new ProtocolCodec(p).getVersion());
            emit(lines, pn, "getAnc", new ProtocolCodec(p).getAnc());
            emit(lines, pn, "getAncLevel", new ProtocolCodec(p).getAncLevel());
            emit(lines, pn, "getAudioLdac", new ProtocolCodec(p).getAudioLdac());
            emit(lines, pn, "getConnectMul", new ProtocolCodec(p).getConnectMul());
            emit(lines, pn, "getAncList", new ProtocolCodec(p).getAncList());
            emit(lines, pn, "getKey", new ProtocolCodec(p).getKey());
            emit(lines, pn, "getEq", new ProtocolCodec(p).getEq());
            emit(lines, pn, "getGameMode", new ProtocolCodec(p).getGameMode());
            emit(lines, pn, "getTouch", new ProtocolCodec(p).getTouch());
            emit(lines, pn, "getEarDetection", new ProtocolCodec(p).getEarDetection());
            emit(lines, pn, "getAncTransLevel", new ProtocolCodec(p).getAncTransLevel());
            emit(lines, pn, "getDingLevel", new ProtocolCodec(p).getDingLevel());

            for (String k : new String[]{"anc", "trans", "normal", "wind"}) {
                emit(lines, pn, "setNoiseMode=" + k, new ProtocolCodec(p).setNoiseMode(k));
            }
            for (String k : new String[]{"aac", "ldac", "lhdc"}) {
                emit(lines, pn, "setCodec=" + k, new ProtocolCodec(p).setCodec(k));
            }
            for (String k : new String[]{"hifi", "pop", "rock", "light"}) {
                emit(lines, pn, "setEq=" + k, new ProtocolCodec(p).setEq(k));
            }
            emit(lines, pn, "setGame=on", new ProtocolCodec(p).setGame(true));
            emit(lines, pn, "setGame=off", new ProtocolCodec(p).setGame(false));
            emit(lines, pn, "setTouch=on", new ProtocolCodec(p).setTouch(true));
            emit(lines, pn, "setTouch=off", new ProtocolCodec(p).setTouch(false));
            emit(lines, pn, "setEarDetection=on", new ProtocolCodec(p).setEarDetection(true));
            emit(lines, pn, "setEarDetection=off", new ProtocolCodec(p).setEarDetection(false));
            emit(lines, pn, "setSpatial=on", new ProtocolCodec(p).setSpatial(true));
            emit(lines, pn, "setSpatial=off", new ProtocolCodec(p).setSpatial(false));
            emit(lines, pn, "setDual=on", new ProtocolCodec(p).setDual(true));
            emit(lines, pn, "setDual=off", new ProtocolCodec(p).setDual(false));

            for (int lv = 0; lv <= 5; lv++) {
                emit(lines, pn, "setAncLevel=" + lv, new ProtocolCodec(p).setAncLevel(lv));
                emit(lines, pn, "setTransLevel=" + lv, new ProtocolCodec(p).setTransLevel(lv));
            }
            for (int t = 0; t <= 4; t++) {
                emit(lines, pn, "setFind=" + t, new ProtocolCodec(p).setFind(t));
            }
            for (int lv = 0; lv <= 6; lv++) {
                emit(lines, pn, "setDingLevel=" + lv, new ProtocolCodec(p).setDingLevel(lv));
            }
            if (p == ProtocolCodec.Profile.RSV2) {
                ProtocolCodec c = new ProtocolCodec(p);
                for (int i = 0; i < 3; i++) {
                    emit(lines, pn, "seqTest=" + i, c.getInfo());
                }
            }
        }

        for (String line : Files.readAllLines(Path.of(args[0]), StandardCharsets.UTF_8)) {
            if (line.trim().isEmpty()) continue;
            String[] parts = line.split("\\|", 4);
            ProtocolCodec.Profile p = ProtocolCodec.Profile.valueOf(parts[0]);
            String label = parts[1];
            ProtocolParser parser = new ProtocolParser(p);
            ProtocolParser.State st = new ProtocolParser.State();
            int msgCount = 0;
            byte[] c1 = hexToBytes(parts[2]);
            if (c1.length > 0) msgCount += parser.feed(c1, st).size();
            if (parts.length > 3 && !parts[3].isEmpty()) {
                msgCount += parser.feed(hexToBytes(parts[3]), st).size();
            }
            String state = "left=" + st.left + ";right=" + st.right + ";case=" + st.caseBattery
                    + ";lc=" + st.leftCharging + ";rc=" + st.rightCharging
                    + ";mode=" + st.mode + ";codec=" + st.codec + ";eq=" + st.eq
                    + ";version=" + st.version
                    + ";game=" + bool(st.game) + ";detection=" + bool(st.detection)
                    + ";touch=" + bool(st.touch) + ";spatial=" + bool(st.spatial)
                    + ";dual=" + bool(st.dual)
                    + ";anc=" + st.ancLevel + ";trans=" + st.transLevel + ";ding=" + st.dingLevel;
            lines.add("PARSE|" + p.name() + "|" + label + "|" + state + "|msgCount=" + msgCount);
        }
        Files.write(Path.of(args[1]), (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
    }
}
