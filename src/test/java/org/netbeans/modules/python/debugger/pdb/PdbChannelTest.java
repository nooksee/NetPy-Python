package org.netbeans.modules.python.debugger.pdb;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;
import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;

public class PdbChannelTest {

    private Process child;
    private PdbChannel channel;
    private final StringBuffer output = new StringBuffer();
    private final CountDownLatch input = new CountDownLatch(1);

    private void start(String program, long millis) throws Exception {
        child = new ProcessBuilder("/usr/bin/python3", "-I", "-B", "-u", "-c",
                "import time, sys, select\n" + program).start();
        channel = new PdbChannel(child, millis, text -> {
            output.append(text);
            if (output.toString().contains("answer?")) {
                input.countDown();
            }
        });
    }

    @After
    public void cleanup() throws Exception {
        if (channel != null) {
            channel.stop(false);
        }
        if (child != null) {
            child.destroyForcibly();
            assertTrue(child.waitFor(2, TimeUnit.SECONDS));
        }
    }

    private CompletableFuture<String> request(String command) {
        return channel.submit(() -> channel.exchange(command, false));
    }

    @Test(timeout = 10000)
    public void oneReplyPerCallerWithoutReadAhead() throws Exception {
        start("""
                print('-> first', flush=True)
                print('(Pd', end='')
                time.sleep(.05)
                print('b)', end='')
                for cmd in ('break demo.py:2', 'clear 1', 'where', 'p value'):
                    assert input() == cmd
                    assert not select.select([sys.stdin], [], [], .08)[0]
                    print(cmd + ' reply(Pdb)', end='')
                    if cmd != 'where':
                        print(' ', end='')
                assert input() == 'quit'
                """, 2000);
        assertEquals("-> first\n", request(null).get(3, TimeUnit.SECONDS));
        var add = request("break demo.py:2");
        var clear = new CompletableFuture<String>();
        SwingUtilities.invokeAndWait(() -> request("clear 1").thenAccept(clear::complete));
        var where = request("where");
        var value = request("p value");
        assertEquals("break demo.py:2 reply", add.get(3, TimeUnit.SECONDS));
        assertEquals("clear 1 reply", clear.get(3, TimeUnit.SECONDS));
        assertEquals("where reply", where.get(3, TimeUnit.SECONDS));
        assertEquals("p value reply", value.get(3, TimeUnit.SECONDS));
        var quit = request("quit");
        assertFalse(channel.finished().get(3, TimeUnit.SECONDS));
        assertTrue(quit.isCompletedExceptionally());
        assertTrue(child.waitFor(2, TimeUnit.SECONDS));
        assertEquals(0, child.exitValue());
    }

    @Test(timeout = 10000)
    public void promptInsideDisplayedSource() throws Exception {
        start("""
                print('> demo.py(1)<module>()')
                print("-> message = '(Pdb)", end='')
                time.sleep(.05)
                print("'")
                print('(Pdb)', end='')
                assert input() == 'where'
                print('> demo.py(1)<module>()')
                print("-> message = '(Pdb)'")
                print('(Pd', end='')
                time.sleep(.05)
                print('b) ', end='')
                assert input() == 'p 7*6'
                print('42')
                print('(Pdb)', end='')
                input()
                """, 2000);
        String display = "> demo.py(1)<module>()\n-> message = '(Pdb)'\n";
        var first = request(null);
        var stack = request("where");
        var value = request("p 7*6");
        assertEquals(display, first.get(3, TimeUnit.SECONDS));
        assertEquals(display, stack.get(3, TimeUnit.SECONDS));
        assertEquals("42\n", value.get(3, TimeUnit.SECONDS));
    }

    @Test(timeout = 10000)
    public void markersInsideLocationsBelongToTheStack() throws Exception {
        start("""
                print('> /work/(Pdb)', end='')
                time.sleep(.05)
                print('/demo.py(1)<module>()')
                print('(Pdb)', end='')
                assert input() == 'where'
                print('  /work/(Pdb)/caller.py(7)outer()')
                print('> /work/(Pdb)/demo.py(1)<module>()')
                print('(Pdb)', end='')
                assert input() == 'disable 1'
                print('Disabled breakpoint 1 at /work/(Pdb)/demo.py:1')
                print('(Pdb)', end='')
                input()
                """, 2000);
        var first = request(null);
        var stack = request("where");
        var disable = request("disable 1");
        String location = "> /work/(Pdb)/demo.py(1)<module>()\n";
        assertEquals(location, first.get(3, TimeUnit.SECONDS));
        assertEquals("  /work/(Pdb)/caller.py(7)outer()\n" + location,
                stack.get(3, TimeUnit.SECONDS));
        assertEquals("Disabled breakpoint 1 at /work/(Pdb)/demo.py:1\n",
                disable.get(3, TimeUnit.SECONDS));
    }

    @Test(timeout = 10000)
    public void markersInsideQuotedValuesDoNotShiftQueuedReplies() throws Exception {
        start("""
                assert input() == 'whatis message ;; p message'
                print("<class 'str'>")
                print(repr("before '(Pdb)' after (Pdb)"))
                print('(Pd', end='')
                time.sleep(.05)
                print('b)', end='')
                assert input() == 'p 7*6'
                print('42')
                print('(Pdb)', end='')
                assert input() == 'where'
                print('> demo.py(2)<module>()')
                print('(Pdb)', end='')
                input()
                """, 2000);
        var value = request("whatis message ;; p message");
        var number = request("p 7*6");
        var stack = request("where");
        assertEquals("<class 'str'>\n\"before '(Pdb)' after (Pdb)\"\n",
                value.get(3, TimeUnit.SECONDS));
        assertEquals("42\n", number.get(3, TimeUnit.SECONDS));
        assertEquals("> demo.py(2)<module>()\n", stack.get(3, TimeUnit.SECONDS));
    }

    @Test(timeout = 10000)
    public void runningProgramReadsConsoleButNotQueuedCommands() throws Exception {
        start("""
                assert input() == 'continue'
                assert input('answer?') == 'hello'
                print('> demo.py(3)inner()')
                print('(Pdb)', end='')
                assert input() == 'where'
                print('inner(Pdb)', end='')
                input()
                """, 500);
        var run = channel.submit(() -> channel.exchange("continue", true));
        var where = request("where");
        assertTrue(input.await(3, TimeUnit.SECONDS));
        Thread.sleep(750);
        assertTrue(channel.programInput("hello"));
        assertTrue(run.get(2, TimeUnit.SECONDS).contains("inner()"));
        assertEquals("inner", where.get(2, TimeUnit.SECONDS));
        assertFalse(channel.programInput("anything"));
    }

    @Test(timeout = 10000)
    public void timeoutReleasesPipeAndQueueEvenAfterCancellation() throws Exception {
        start("input(); print('(Pd', end=''); time.sleep(20)", 500);
        var lost = request("break demo.py:2");
        var queued = request("where");
        lost.cancel(true);
        assertTrue(channel.finished().get(3, TimeUnit.SECONDS));
        assertTrue(queued.isCompletedExceptionally());
        assertTrue(child.waitFor(2, TimeUnit.SECONDS));
        assertFalse(child.isAlive());
        start("print('fresh(Pdb)', end=''); input()", 2000);
        assertEquals("fresh", request(null).get(3, TimeUnit.SECONDS));
    }

    @Test(timeout = 10000)
    public void replyDeadlineResumesWhenExecutionStops() throws Exception {
        start("input(); print('> demo.py(4)outer()'); time.sleep(20)", 500);
        var step = channel.submit(() -> channel.exchange("step", true));
        assertTrue(channel.finished().get(3, TimeUnit.SECONDS));
        assertTrue(step.isCompletedExceptionally());
        assertTrue(child.waitFor(2, TimeUnit.SECONDS));
    }

    @Test(timeout = 10000)
    public void stopIndependentOfBlockedRead() throws Exception {
        start("input(); print('answer?', end=''); time.sleep(20)", 5000);
        var run = channel.submit(() -> channel.exchange("next", true));
        assertTrue(input.await(3, TimeUnit.SECONDS));
        var waiting = request("break demo.py:5");
        SwingUtilities.invokeAndWait(() -> channel.stop(false));
        assertFalse(channel.finished().get(2, TimeUnit.SECONDS));
        assertTrue(run.isCompletedExceptionally());
        assertTrue(waiting.isCompletedExceptionally());
        assertTrue(child.waitFor(2, TimeUnit.SECONDS));
    }
}
