package dev.chunkover.shandy.runtime;
import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
class FullscreenTargetPairTest {
 @Test void allocatesDistinctTargetsAndReusesDimensions(){
  AtomicInteger n=new AtomicInteger();var p=new FullscreenTargetPair<Fake>((l,w,h)->new Fake(l,w,h,n.incrementAndGet()));
  p.resize(1280,720);var old=p.current();assertNotSame(old.first(),old.second());p.resize(1280,720);
  assertSame(old,p.current());assertEquals(2,n.get());p.close();assertTrue(old.first().closed);assertTrue(old.second().closed);
 }
 @Test void failedSecondAllocationPreservesPreviousPair(){
  AtomicInteger n=new AtomicInteger();var p=new FullscreenTargetPair<Fake>((l,w,h)->{if(n.incrementAndGet()==4)throw new IllegalStateException("allocation");return new Fake(l,w,h,n.get());});
  p.resize(800,600);var old=p.current();assertThrows(IllegalStateException.class,()->p.resize(1920,1080));
  assertSame(old,p.current());assertFalse(old.first().closed);assertFalse(old.second().closed);p.close();
 }
 @Test void resizeReplacesBothOldTargets(){
  var p=new FullscreenTargetPair<Fake>((l,w,h)->new Fake(l,w,h,0));p.resize(640,480);var old=p.current();p.resize(1920,1080);
  assertNotSame(old,p.current());assertTrue(old.first().closed);assertTrue(old.second().closed);
  assertEquals(1920,p.current().first().width);assertEquals(1080,p.current().second().height);p.close();
 }
 @Test void closeAttemptsBothAndIsIdempotent(){
  AtomicInteger n=new AtomicInteger();var p=new FullscreenTargetPair<AutoCloseable>((l,w,h)->()->{n.incrementAndGet();if(l.equals("A"))throw new IllegalStateException();});
  p.resize(320,200);assertThrows(IllegalStateException.class,p::close);assertEquals(2,n.get());assertFalse(p.isAllocated());p.close();assertEquals(2,n.get());
 }
 @Test void rejectsInvalidDimensionsAndAliasedTargets(){
  var p=new FullscreenTargetPair<Fake>((l,w,h)->new Fake(l,w,h,0));assertThrows(IllegalArgumentException.class,()->p.resize(0,10));
  Fake same=new Fake("same",10,10,0);var q=new FullscreenTargetPair<Fake>((l,w,h)->same);
  assertThrows(IllegalStateException.class,()->q.resize(10,10));assertTrue(same.closed);
 }
 static class Fake implements AutoCloseable {final int width,height;boolean closed;Fake(String l,int w,int h,int n){width=w;height=h;}public void close(){closed=true;}}
}