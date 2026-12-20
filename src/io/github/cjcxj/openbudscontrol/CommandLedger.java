package io.github.cjcxj.openbudscontrol;

/** Pending writes for one V2 transport generation. Time is monotonic milliseconds. */
final class CommandLedger {
    static final class Write {
        final int type;
        final long sent;
        final String label;
        Write(int type,long sent,String label) {this.type=type;this.sent=sent;this.label=label;}
    }
    private final Write[] writes=new Write[256];
    void sent(byte[] frame,String label,long now) {
        if(frame==null||frame.length<6||frame[0]!=(byte)0xff) return;
        int type=frame[3]&255;
        writes[frame[1]&255]=type==0xfa?null:new Write(type,now,label);
    }
    Write take(int seq,byte[] value,long now) {
        if(seq<0||seq>255||value==null||value.length<1||value.length>2) return null;
        Write w=writes[seq];
        writes[seq]=null;
        return w!=null && now>=w.sent && now-w.sent<=8000 ? w : null;
    }
    static boolean accepted(byte[] value) {
        return value!=null && (value.length==1 || value.length==2) && value[0]==0 && value[value.length-1]==0;
    }
}
