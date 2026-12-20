package downloader;

import java.net.URI;

public class Task {

    public enum State { WAITING, RUNNING, RETRYING, DONE, FAILED, CANCELLED, BAD_URL }

    public final int num;                 
    public final URI uri;                 

    public volatile String fileName = "";
    public volatile State state = State.WAITING;
    public volatile long total = -1;     
    public volatile long downloaded = 0;
    public volatile int attempts = 0;
    public volatile boolean cancelled = false;
    public volatile String error = "";

    public long startedAt = 0;
    public long finishedAt = 0;

    public Task(int num, URI uri) {
        this.num = num;
        this.uri = uri;
    }

    public boolean isTerminal() {
        State s = state;
        return s == State.DONE || s == State.FAILED
            || s == State.CANCELLED || s == State.BAD_URL;
    }
}
