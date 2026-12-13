package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.FullscreenEffectChainPlan;
import dev.chunkover.shandy.api.RenderPassProfile;
import dev.chunkover.shandy.api.ShaderResourceId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/** Loader-neutral, frame-scoped orchestration for an ordered fullscreen chain. */
public final class FullscreenEffectChainController<S,P,A extends AutoCloseable> implements AutoCloseable {
 private final Backend<S,P,A> backend;
 private final FullscreenEffectChainPlan plan;
 private final AutoCloseable registration;
 private boolean closed;
 private FullscreenEffectChainController(Backend<S,P,A> backend,FullscreenEffectChainPlan plan){
  this.backend=Objects.requireNonNull(backend);this.plan=Objects.requireNonNull(plan);
  for(var pass:plan.passes())backend.registerProgram(pass.effect().program(),RenderPassProfile.FULLSCREEN_COLOR);
  backend.registerProgram(plan.compositeProgram(),RenderPassProfile.COLOR_ONLY);
  registration=Objects.requireNonNull(backend.registerFrameListener(this::renderFrame));
 }
 public static <S,P,A extends AutoCloseable> FullscreenEffectChainController<S,P,A> install(Backend<S,P,A> b,FullscreenEffectChainPlan p){return new FullscreenEffectChainController<>(b,p);}
 public FullscreenEffectChainPlan plan(){return plan;}
 private void renderFrame(S snapshot){
  if(closed)return;
  List<Lease<P>> leases=new ArrayList<>(plan.passes().size());Lease<P> composite=null;A sampler=null;Throwable primary=null;
  try{
   // Acquire all generations before drawing: never leave a partial chain.
   for(var pass:plan.passes()){Optional<? extends Lease<P>> l=backend.tryAcquirePipeline(pass.effect().program());if(l.isEmpty())return;leases.add(l.orElseThrow());}
   Optional<? extends Lease<P>> c=backend.tryAcquirePipeline(plan.compositeProgram());if(c.isEmpty())return;
   composite=c.orElseThrow();sampler=backend.createSampler();
   for(int i=0;i<plan.passes().size();i++)backend.renderPass(snapshot,plan.passes().get(i),leases.get(i),sampler);
   backend.composite(snapshot,plan.finalBuffer(),composite,sampler);
  }catch(RuntimeException|Error e){primary=e;throw e;}
  catch(Exception e){primary=e;throw new IllegalStateException("Fullscreen chain execution failed",e);}
  finally{
   Throwable cleanup=null;
   if(sampler!=null)try{sampler.close();}catch(Exception|Error e){cleanup=append(cleanup,e);}
   if(composite!=null)try{composite.close();}catch(Exception|Error e){cleanup=append(cleanup,e);}
   for(int i=leases.size()-1;i>=0;i--)try{leases.get(i).close();}catch(Exception|Error e){cleanup=append(cleanup,e);}
   if(cleanup!=null){if(primary!=null)primary.addSuppressed(cleanup);else if(cleanup instanceof Error e)throw e;else if(cleanup instanceof RuntimeException e)throw e;else throw new IllegalStateException("Failed to release fullscreen chain resources",cleanup);}
  }
 }
 private static Throwable append(Throwable a,Throwable b){if(a==null)return b;a.addSuppressed(b);return a;}
 @Override public void close(){if(closed)return;closed=true;try{registration.close();}catch(RuntimeException|Error e){throw e;}catch(Exception e){throw new IllegalStateException("Failed to unregister fullscreen chain listener",e);}}
 public interface Backend<S,P,A extends AutoCloseable>{
  void registerProgram(ShaderResourceId id,RenderPassProfile profile);
  Optional<? extends Lease<P>> tryAcquirePipeline(ShaderResourceId id);
  A createSampler();
  void renderPass(S snapshot,FullscreenEffectChainPlan.Pass pass,Lease<P> pipeline,A sampler);
  void composite(S snapshot,FullscreenEffectChainPlan.Buffer finalBuffer,Lease<P> pipeline,A sampler);
  AutoCloseable registerFrameListener(Consumer<S> listener);
 }
 public interface Lease<P> extends AutoCloseable{P value();@Override void close();}
}