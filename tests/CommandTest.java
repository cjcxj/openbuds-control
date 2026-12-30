package io.github.cjcxj.openbudscontrol;

import java.util.ArrayList;
import java.util.List;

final class CommandTest {
    static int checks;
    static void check(boolean value){ if(!value)throw new AssertionError("check "+(checks+1));checks++; }
    static void frame(byte[] actual,String expected){
        if(actual==null||!ProtocolCodec.toHex(actual).equals(expected))
            throw new AssertionError("expected "+expected+", got "+ProtocolCodec.toHex(actual));
        checks++;
    }
    public static void main(String[] args){
        ProtocolCodec c=new ProtocolCodec(ProtocolCodec.Profile.RSV2);
        ProtocolParser p=new ProtocolParser(c.profile());
        ProtocolParser.State state=new ProtocolParser.State();
        CommandLedger ledger=new CommandLedger();
        List<String> replies=new ArrayList<>();
        p.listen((seq,type,v)->{
            if(type!=0xfe)return;
            CommandLedger.Write w=ledger.take(seq,v,1010);
            if(w!=null)replies.add(w.label+":"+CommandLedger.accepted(v));
        });
        ledger.sent(c.getInfo(),"query",1000);
        byte[] f=c.setCodec("lhdc");
        check(ProtocolCodec.toHex(f).equals("FF 01 02 2B 02 2F AA"));
        ledger.sent(f,"LHDC",1000);
        ledger.sent(c.setNoiseMode("anc"),"ANC",1001);
        state.codec="ldac";
        p.feed(ProtocolCodec.hex("DD 01 02 FE 04 E1 AA DD 01 02"),state);
        check(replies.isEmpty());
        p.feed(ProtocolCodec.hex("FE 04 E2 AA DD 01 02 FE 04 E2 AA DD 02 03 FE 00 00 E0 AA"),state);
        check(replies.toString().equals("[LHDC:false, ANC:true]"));
        check("ldac".equals(state.codec));
        check(ledger.take(0,new byte[]{0},1002)==null);
        ledger.sent(f,"expired",0);
        check(ledger.take(1,new byte[]{4},9000)==null);
        ledger.sent(f,"new",1000);
        check(ledger.take(1,new byte[0],1001)==null);
        check(ledger.take(1,new byte[3],1001)==null);
        check(ledger.take(1,new byte[]{0},1001)!=null);
        check(!CommandLedger.accepted(new byte[]{4,0}));
        check(!CommandLedger.accepted(new byte[]{0,4}));
        byte[] audio=ProtocolCodec.hex("DD 14 0A E3 01 DD 01 02 FE 04 E2 AA AA F7 AA");
        for(int cut=1;cut<audio.length;cut++){
            List<Integer> events=new ArrayList<>();
            p.listen((seq,type,v)->events.add(type));
            p.feed(java.util.Arrays.copyOf(audio,cut),state);
            check(events.isEmpty());
            p.feed(java.util.Arrays.copyOfRange(audio,cut,audio.length),state);
            check(events.equals(java.util.Collections.singletonList(0xe3)));
        }
        for(int n=0;n<512;n++) {
            byte[] eq=c.setEq("rock");
            ledger.sent(eq,"eq",n);
            check(ledger.take(eq[1]&255,new byte[]{0},n).type==0x2a);
        }
        zt();
        System.out.println("CommandTest PASS: "+checks+" checks including ACK 04, duplicate, expiry and sequence wrap");
    }

    private static void zt() {
        ProtocolCodec z=new ProtocolCodec(ProtocolCodec.Profile.ZT);
        frame(z.getInfo(),"08 EE 00 00 00 01 01 0A 00 02");
        frame(z.getBattery(),"08 EE 00 00 00 01 03 0A 00 04");
        frame(z.getVersion(),"08 EE 00 00 00 0D 01 0A 00 0E");
        frame(z.getAnc(),"08 EE 00 00 00 06 02 0A 00 08");
        frame(z.getEq(),"08 EE 00 00 00 02 01 0A 00 03");
        frame(z.getGameMode(),"08 EE 00 00 00 06 03 0A 00 09");
        frame(z.getTouch(),"08 EE 00 00 00 0A 01 0A 00 0B");
        frame(z.getEarDetection(),"08 EE 00 00 00 0C 01 0A 00 0D");
        frame(z.getAncLevel(),"08 EE 00 00 00 06 07 0A 00 0D");
        frame(z.getAncTransLevel(),"08 EE 00 00 00 06 04 0A 00 0A");
        frame(z.getDingLevel(),"08 EE 00 00 00 0E 03 0A 00 11");
        frame(z.getConnectMul(),"08 EE 00 00 00 08 02 0A 00 0A");
        frame(z.getAudioLdac(),"08 EE 00 00 00 08 01 0A 00 09");
        frame(z.getAncList(),"08 EE 00 00 00 06 05 0A 00 0B");
        frame(z.getKey(),"08 EE 00 00 00 04 01 0A 00 05");
        frame(z.setEq("hifi"),"08 EE 00 00 00 02 81 0B 00 00 84");
        frame(z.setEq("pop"),"08 EE 00 00 00 02 81 0B 00 01 85");
        frame(z.setEq("rock"),"08 EE 00 00 00 02 81 0B 00 02 86");
        frame(z.setEq("light"),"08 EE 00 00 00 02 81 0B 00 03 87");
        check(z.setEq("unknown")==null);
        String[] expected={
            "08 EE 00 00 00 01 01 0A 00 02",
            "08 EE 00 00 00 02 01 0A 00 03",
            "08 EE 00 00 00 06 02 0A 00 08",
            "08 EE 00 00 00 06 03 0A 00 09",
            "08 EE 00 00 00 08 02 0A 00 0A",
            "08 EE 00 00 00 0C 01 0A 00 0D",
            "08 EE 00 00 00 08 01 0A 00 09",
            "08 EE 00 00 00 0E 03 0A 00 11",
            "08 EE 00 00 00 04 01 0A 00 05",
            "08 EE 00 00 00 0A 01 0A 00 0B",
            "08 EE 00 00 00 06 07 0A 00 0D",
            "08 EE 00 00 00 06 04 0A 00 0A",
            "08 EE 00 00 00 06 05 0A 00 0B",
            "08 EE 00 00 00 0D 01 0A 00 0E"
        };
        List<byte[]> queries=z.initQueries();
        check(queries.size()==14);
        for(int i=0;i<expected.length;i++) frame(queries.get(i),expected[i]);
        for(byte[] q:queries) check(!ProtocolCodec.toHex(q).equals(z.getBattery()));
        ProtocolCodec v2=new ProtocolCodec(ProtocolCodec.Profile.RSV2);
        check(v2.getConnectMul()==null&&v2.getAncList()==null&&v2.getKey()==null&&v2.getAncLevel()==null&&v2.getAudioLdac()==null);
    }
}
