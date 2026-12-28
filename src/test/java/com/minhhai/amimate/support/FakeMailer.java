package com.minhhai.amimate.support;

import com.minhhai.amimate.mail.Mailer;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Giữ thư trong RAM. */
public class FakeMailer implements Mailer {
    public record Sent(String to, Mail mail) {
        /** Mã 6 số trong thư, hoặc null. */
        public String code() {
            var m = Pattern.compile("(?m)^(\\d{6})$").matcher(mail.text());
            return m.find() ? m.group(1) : null;
        }
    }

    private final List<Sent> sent = new ArrayList<>();
    private volatile int remaining = 300;

    public synchronized void reset() {
        sent.clear();
        remaining = 300;
    }

    public void setRemaining(int remaining) {
        this.remaining = remaining;
    }

    /** Các thư từ lần hỏi trước. */
    public synchronized List<Sent> takeAll() {
        var all = List.copyOf(sent);
        sent.clear();
        return all;
    }

    @Override
    public int remaining() {
        return remaining;
    }

    @Override
    public synchronized void send(String to, Mail mail) {
        sent.add(new Sent(to, mail));
    }

    @Override
    public void sendToTeam(Mail mail) {
        send("team", mail);
    }
}
