package dev.chunkover.shandy.runtime;
import java.util.Objects;
/** Transactional owner for two distinct, equally-sized fullscreen targets. */
public final class FullscreenTargetPair<T extends AutoCloseable> implements AutoCloseable {
 private final Factory<T> factory; private Pair<T> current; private int width,height;
 public FullscreenTargetPair(Factory<T> factory){this.factory=Objects.requireNonNull(factory,"factory");}
 public void resize(int w,int h){
  if(w<=0||h<=0)throw new IllegalArgumentException("Fullscreen target dimensions must be positive");
  if(current!=null&&width==w&&height==h)return;
  T a=Objects.requireNonNull(factory.create("A",w,h),"factory returned null for target A");
  T b;
  try{b=Objects.requireNonNull(factory.create("B",w,h),"factory returned null for target B");}
  catch(RuntimeException|Error e){closeAfterFailure(a,e);throw e;}
  if(a==b){IllegalStateException e=new IllegalStateException("Fullscreen target factory must create distinct targets");closeAfterFailure(a,e);throw e;}
  Pair<T> old=current;current=new Pair<>(a,b);width=w;height=h;closePair(old);
 }
 public Pair<T> current(){if(current==null)throw new IllegalStateException("Fullscreen target pair has not been allocated");return current;}
 public boolean isAllocated(){return current!=null;}
 public int width(){ensureAllocated();return width;} public int height(){ensureAllocated();return height;}
 public void close(){Pair<T> old=current;current=null;width=0;height=0;closePair(old);}
 private void ensureAllocated(){if(current==null)throw new IllegalStateException("Fullscreen target pair has not been allocated");}
 private static void closePair(Pair<? extends AutoCloseable> p){
  if(p==null)return;Throwable f=null;
  try{p.first().close();}catch(Exception|Error e){f=e;}
  try{p.second().close();}catch(Exception|Error e){if(f==null)f=e;else f.addSuppressed(e);}
  if(f instanceof Error e)throw e;if(f instanceof RuntimeException e)throw e;
  if(f instanceof Exception e)throw new IllegalStateException("Failed to close fullscreen target pair",e);
 }
 private static void closeAfterFailure(AutoCloseable r,Throwable original){try{r.close();}catch(Exception|Error e){original.addSuppressed(e);}}
 @FunctionalInterface public interface Factory<T>{T create(String label,int width,int height);}
 public record Pair<T>(T first,T second){
  public Pair{Objects.requireNonNull(first,"first");Objects.requireNonNull(second,"second");if(first==second)throw new IllegalArgumentException("Fullscreen targets must be distinct instances");}
 }
}