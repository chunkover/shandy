package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.function.Consumer;
import static org.junit.jupiter.api.Assertions.*;

class FullscreenEffectChainControllerTest {
 @Test void statisticsSnapshotRetainsLegacyConstructorCompatibility(){
  var snapshot=new FullscreenChainStatistics.Snapshot(1,1,0,0,2,1,100,80);
  assertEquals(0,snapshot.pipelineAcquisitionNanos());
  assertEquals(100,snapshot.totalExecutionNanos());
  assertEquals(0,snapshot.maxPipelineAcquisitionNanos());
 }
 @Test void acquiresEverythingBeforeOrderedPassesAndComposite(){
  Fake b=new Fake();var c=FullscreenEffectChainController.install(b,plan(3));b.listener.accept("frame");
  assertEquals(List.of("pass:SCENE:A","pass:BUFFER_A:B","pass:BUFFER_B:A","composite:A"),b.events.stream().filter(x->x.startsWith("pass:")||x.startsWith("composite:")).toList());
  assertEquals(3,b.events.stream().filter(x->x.startsWith("close:shandy:examples/post/grayscale")).count());
  assertTrue(b.events.indexOf("sampler")<b.events.indexOf("acquire:shandy:examples/post/copy"), "sampler is prepared with the generation before frame execution");
  c.close();c.close();assertEquals(1,b.listenerCloses);
 }
 @Test void submitsAllPassesAndCompositeOnceThroughOneFrameBatch(){
  Fake b=new Fake();var c=FullscreenEffectChainController.install(b,plan(3));b.listener.accept("frame");
  assertEquals(1,b.events.stream().filter("frame-begin"::equals).count());
  assertEquals(1,b.events.stream().filter("frame-submit"::equals).count());
  assertEquals(1,b.events.stream().filter("frame-close"::equals).count());
  assertTrue(b.events.indexOf("frame-submit")>b.events.indexOf("composite:A"));
  var timing=c.statisticsSnapshot();
  assertEquals(1,timing.framesCompleted());
  assertTrue(timing.pipelineAcquisitionNanos()>=0);
  assertTrue(timing.commandRecordingNanos()>=0);
  assertTrue(timing.commandSubmissionNanos()>=0);
  assertTrue(timing.resourceCleanupNanos()>=0);
  assertTrue(timing.maxPipelineAcquisitionNanos()>=0);
  assertTrue(timing.maxCommandRecordingNanos()>=0);
  assertTrue(timing.maxCommandSubmissionNanos()>=0);
  assertTrue(timing.maxResourceCleanupNanos()>=0);
  assertTrue(timing.averagePipelineAcquisitionNanos()>=0);
  assertTrue(timing.averageCommandRecordingNanos()>=0);
  assertTrue(timing.averageCommandSubmissionNanos()>=0);
  assertTrue(timing.averageResourceCleanupNanos()>=0);
  c.close();
 }
 @Test void acquiresOneRegistrationPerUniqueProgramAndReleasesOnClose(){
  Fake b=new Fake();var c=FullscreenEffectChainController.install(b,plan(3));
  assertEquals(2,b.programRegistrationAcquisitions);
  assertEquals(0,b.programRegistrationReleases);
  c.close();c.close();
  assertEquals(2,b.programRegistrationReleases);
 }
 @Test void unavailableLaterPipelineSkipsEntireFrameAndReleasesEarlierLeases(){
  Fake b=new Fake();b.unavailableAt=2;var c=FullscreenEffectChainController.install(b,plan(3));b.listener.accept("frame");
  assertFalse(b.events.stream().anyMatch(x->x.startsWith("pass:")||x.startsWith("composite:")));
  assertEquals(1,b.events.stream().filter(x->x.startsWith("close:")).count());assertTrue(b.events.contains("sampler"));assertFalse(b.events.contains("close:sampler"));c.close();assertTrue(b.events.contains("close:sampler"));
 }
 @Test void releasesAllFrameResourcesWhenPassFails(){
  Fake b=new Fake();b.fail=true;var c=FullscreenEffectChainController.install(b,plan(2));
  assertThrows(IllegalStateException.class,()->b.listener.accept("frame"));
  assertEquals(2,b.events.stream().filter(x->x.startsWith("close:shandy:examples/post/grayscale")).count());
  assertFalse(b.events.contains("close:sampler"));assertTrue(b.events.contains("close:shandy:examples/post/copy"));
  assertTrue(b.events.contains("frame-close"));assertFalse(b.events.contains("frame-submit"));c.close();assertTrue(b.events.contains("close:sampler"));
 }
 @Test void retriesListenerUnregistrationAfterFailure(){
  Fake b=new Fake();b.listenerCloseFailures=1;var c=FullscreenEffectChainController.install(b,plan(1));
  assertThrows(IllegalStateException.class,c::close);b.listener.accept("after failed close");
  assertTrue(b.events.stream().anyMatch(x->x.startsWith("pass:")));
  c.close();c.close();assertEquals(2,b.listenerCloseAttempts);
  int passCount=(int)b.events.stream().filter(x->x.startsWith("pass:")).count();
  b.listener.accept("after close");assertEquals(passCount,b.events.stream().filter(x->x.startsWith("pass:")).count());
 }
 @Test void cleansUpListenerIfRegistrationReturnsNull(){
  Fake b=new Fake();b.nullRegistration=true;
  assertThrows(NullPointerException.class,()->FullscreenEffectChainController.install(b,plan(1)));
  assertEquals(0,b.listenerCloses);
  assertEquals(2,b.programRegistrationAcquisitions);
  assertEquals(2,b.programRegistrationReleases);
  assertTrue(b.events.contains("close:sampler"));
 }
 @Test void publishesLiveParameterUpdatesWithoutChangingPassPrograms(){
  Fake b=new Fake();var c=FullscreenEffectChainController.install(b,parameterizedPlan());
  c.updateParameters(List.of(Effects.grayscale(),Effects.vignette(0.9)));
  b.listener.accept("updated");
  assertEquals(0.9f,b.vignetteStrength,0.0001f);
  assertEquals(3,b.events.stream().filter(x->x.startsWith("register:")).count());
  c.close();
 }
 @Test void rejectsParameterUpdatesThatChangeEffectOrderOrIdentity(){
  Fake b=new Fake();var c=FullscreenEffectChainController.install(b,parameterizedPlan());
  assertThrows(IllegalArgumentException.class,
    ()->c.updateParameters(List.of(Effects.vignette(0.2),Effects.grayscale())));
  assertThrows(IllegalArgumentException.class,
    ()->c.updateParameters(List.of(Effects.grayscale())));
  c.close();
 }
 @Test void invalidParameterUpdateLeavesPreviousGenerationUntouched(){
  Fake b=new Fake();var c=FullscreenEffectChainController.install(b,parameterizedPlan());
  assertThrows(IllegalArgumentException.class,
    ()->c.updateParameters(List.of(Effects.grayscale(),new RenderEffect("shandy:vignette",Map.of("strength",1.5)))));
  b.listener.accept("still previous");
  assertEquals(0.2f,b.vignetteStrength,0.0001f);
  c.close();
 }
 @Test void updatesLogicalBlurParametersAcrossBothExpandedPasses(){
  Fake b=new Fake();
  var original=blurPlan(2.0);
  var replacement=blurPlan(8.0);
  var controller=FullscreenEffectChainController.install(b,original);
  controller.updateEffectParameters(replacement);
  b.listener.accept("blur-updated");
  assertEquals(List.of(8.0f,8.0f),b.blurRadii);
  assertEquals(List.of(0.0f,1.0f),b.blurAxes);
  controller.close();
 }
 @Test void rejectsParameterUpdatesAfterClose(){
  Fake b=new Fake();var c=FullscreenEffectChainController.install(b,parameterizedPlan());c.close();
  assertThrows(IllegalStateException.class,
    ()->c.updateParameters(List.of(Effects.grayscale(),Effects.vignette(0.5))));
 }
 static FullscreenEffectChainPlan plan(int n){var b=RenderPipelines.create().source(RenderSource.WORLD);for(int i=0;i<n;i++)b.effect(Effects.grayscale());return FullscreenEffectPlans.resolveChain(EffectPlans.resolve(b.output(RenderTarget.SCREEN).build()).plan().orElseThrow()).orElseThrow();}
 static FullscreenEffectChainPlan parameterizedPlan(){var b=RenderPipelines.create().source(RenderSource.WORLD).effect(Effects.grayscale()).effect(Effects.vignette(0.2));return FullscreenEffectPlans.resolveChain(EffectPlans.resolve(b.output(RenderTarget.SCREEN).build()).plan().orElseThrow()).orElseThrow();}
 static FullscreenEffectChainPlan blurPlan(double radius){var b=RenderPipelines.create().source(RenderSource.WORLD).effect(Effects.blur(radius));return FullscreenEffectPlans.resolveChain(EffectPlans.resolve(b.output(RenderTarget.SCREEN).build()).plan().orElseThrow()).orElseThrow();}
 static class Fake implements FullscreenEffectChainController.Backend<String,String,Sampler>{
  List<String> events=new ArrayList<>();List<Float> blurRadii=new ArrayList<>(),blurAxes=new ArrayList<>();Consumer<String> listener;int listenerCloses,listenerCloseAttempts,acquires,unavailableAt=-1,listenerCloseFailures,programRegistrationAcquisitions,programRegistrationReleases;boolean fail,nullRegistration;float vignetteStrength=Float.NaN;
  public void registerProgram(ShaderResourceId id,RenderPassProfile p,boolean parameterized){events.add("register:"+id.namespace()+":"+id.path());}
  public AutoCloseable acquireProgram(ShaderResourceId id,RenderPassProfile p,boolean parameterized){
   registerProgram(id,p,parameterized);programRegistrationAcquisitions++;
   return ()->programRegistrationReleases++;
  }
  public Optional<? extends FullscreenEffectChainController.Lease<String>> tryAcquirePipeline(ShaderResourceId id){events.add("acquire:"+id.namespace()+":"+id.path());if(++acquires==unavailableAt)return Optional.empty();return Optional.of(new L(id.namespace()+":"+id.path(),events));}
  public FullscreenEffectChainController.FrameSubmission beginFrame(){
   events.add("frame-begin");
   return new FullscreenEffectChainController.FrameSubmission(){
    public void submit(){events.add("frame-submit");}
    public void close(){events.add("frame-close");}
   };
  }
  public Sampler createSampler(){events.add("sampler");return new Sampler(events);}
  public void renderPass(String s,FullscreenEffectChainPlan.Pass p,FullscreenEffectChainController.Lease<String> l,Sampler a,EffectParameterBlock parameters){events.add("pass:"+p.input()+":"+p.output());if(parameters.parameterCount()==1)vignetteStrength=parameters.data().getFloat(0);if(parameters.parameterCount()==2){blurRadii.add(parameters.data().getFloat(0));blurAxes.add(parameters.data().getFloat(16));}if(fail)throw new IllegalStateException("pass failure");}
  public void composite(String s,FullscreenEffectChainPlan.Buffer f,FullscreenEffectChainController.Lease<String> l,Sampler a){events.add("composite:"+f);}
  public AutoCloseable registerFrameListener(Consumer<String> c){listener=c;if(nullRegistration)return null;return ()->{listenerCloseAttempts++;if(listenerCloseFailures-->0)throw new IllegalStateException("unregister failed");listenerCloses++;};}
 }
 record L(String id,List<String> events) implements FullscreenEffectChainController.Lease<String>{public String value(){return id;}public void close(){events.add("close:"+id);}}
 record Sampler(List<String> events) implements AutoCloseable{public void close(){events.add("close:sampler");}}
}
