package local.mocha.offset;

import static java.nio.charset.StandardCharsets.UTF_8;

public final class LastFmTest {
    public static void main(String[] args) throws Exception {
        String info = "<lfm status='ok'><track><name>夜 + 1</name><artist><name>A &amp; B</name></artist>"
                + "<userloved>1</userloved></track></lfm>";
        LastFm api = new LastFm("key","secret",(write,form) -> {
            if (!write) {
                assert form.contains("username=user") && !form.contains("session");
                return info.getBytes(UTF_8);
            }
            assert form.equals("api_key=key&api_sig=d164f2f394a6e02a2b6f7043714a3647&artist=A+%26+B"
                    + "&method=track.love&sk=session&track=%E5%A4%9C+%2B+1") : form;
            return "<lfm status='ok'/>".getBytes(UTF_8);
        });
        api.setLoved("session","A & B","夜 + 1",true);
        assert api.loved("user","A & B","夜 + 1");
        LastFm unlove = new LastFm("key","secret",(write,form) -> {
            assert !write || form.contains("method=track.unlove&");
            return (write ? "<lfm status='ok'/>" : info.replace(">1<",">0<")).getBytes(UTF_8);
        });
        unlove.setLoved("session","A & B","夜 + 1",false);
        assert !unlove.loved("user","A & B","夜 + 1");

        int[] reads = {0};
        LastFm delayed = new LastFm("key","secret",(write,form) -> {
            if (write) return "<lfm status='ok'/>".getBytes(UTF_8);
            return (reads[0]++ == 0 ? info.replace(">1<",">0<") : info).getBytes(UTF_8);
        });
        delayed.setLovedAndVerify("session","user","A & B","夜 + 1",true);
        assert reads[0] == 2;

        for (String bad : new String[]{info.replace("夜","Day"),info.replace("A &amp; B","Other"),
                info.replace("<userloved>1</userloved>",""),"<lfm status='failed'><error code='9'/></lfm>"}) {
            try {
                new LastFm("key","secret",(write,form) -> bad.getBytes(UTF_8)).loved("user","A & B","夜 + 1");
                throw new AssertionError("Unverified heart state accepted");
            } catch (LastFm.Failure expected) {
                assert !expected.getMessage().isEmpty();
            }
        }
    }
}
