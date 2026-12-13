/*
 * Copyright 2016 FabricMC
 * Copyright 2026 IroriPowered
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Modified from Fabric Loader's net/fabricmc/loader/impl/launch/knot/MixinServiceKnot.java for Hyinit.
 */
package cc.irori.hyinit.mixin;

import cc.irori.hyinit.ConfigCollector;
import cc.irori.hyinit.Main;
import cc.irori.hyinit.util.UrlUtil;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.launch.platform.MixinPlatformAgentDefault;
import org.spongepowered.asm.launch.platform.container.ContainerHandleURI;
import org.spongepowered.asm.launch.platform.container.IContainerHandle;
import org.spongepowered.asm.logging.ILogger;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.mixin.transformer.IMixinTransformerFactory;
import org.spongepowered.asm.service.*;
import org.spongepowered.asm.util.IConsumer;

public class HyinitMixinService extends MixinServiceAbstract
        implements IClassProvider, IClassBytecodeProvider, ITransformerProvider, IClassTracker {

    private static HyinitClassLoader gameClassLoader;
    private static IMixinTransformer transformer;
    private static IConsumer<MixinEnvironment.Phase> phaseConsumer;
    private static Map<String, byte[]> configContents = Map.of();

    public static void setGameClassLoader(HyinitClassLoader loader) {
        gameClassLoader = loader;
    }

    public static void setConfigResources(Map<String, byte[]> contents) {
        configContents = Map.copyOf(contents);
    }

    public static IMixinTransformer getTransformer() {
        return transformer;
    }

    public byte[] getClassBytes(String name, boolean runTransformers) throws ClassNotFoundException, IOException {
        byte[] classBytes = gameClassLoader.getClassByteArray(name, runTransformers);

        if (classBytes != null) {
            return classBytes;
        } else {
            throw new ClassNotFoundException(name);
        }
    }

    @Override
    public ClassNode getClassNode(String name) throws ClassNotFoundException, IOException {
        return getClassNode(name, true);
    }

    @Override
    public ClassNode getClassNode(String name, boolean runTransformers) throws ClassNotFoundException, IOException {
        return getClassNode(name, runTransformers, 0);
    }

    @Override
    public ClassNode getClassNode(String name, boolean runTransformers, int readerFlags)
            throws ClassNotFoundException, IOException {
        ClassReader reader = new ClassReader(getClassBytes(name, runTransformers));
        ClassNode node = new ClassNode();
        reader.accept(node, readerFlags);
        MixinConditions.apply(name, node);
        return node;
    }

    @Override
    public URL[] getClassPath() {
        return new URL[0];
    }

    @Override
    public Class<?> findClass(String name) throws ClassNotFoundException {
        return gameClassLoader.loadClass(name);
    }

    @Override
    public Class<?> findClass(String name, boolean initialize) throws ClassNotFoundException {
        return Class.forName(name, initialize, gameClassLoader);
    }

    @Override
    public Class<?> findAgentClass(String name, boolean initialize) throws ClassNotFoundException {
        return Class.forName(name, initialize, Main.class.getClassLoader());
    }

    @Override
    public String getName() {
        return "Hyinit";
    }

    @Override
    public boolean isValid() {
        return true;
    }

    @Override
    public void offer(IMixinInternal internal) {
        if (internal instanceof IMixinTransformerFactory factory) {
            transformer = factory.createTransformer();
        }
    }

    @Override
    public void wire(MixinEnvironment.Phase phase, IConsumer<MixinEnvironment.Phase> consumer) {
        super.wire(phase, consumer);
        phaseConsumer = consumer;
    }

    public static void gotoPhase(MixinEnvironment.Phase phase) {
        if (phaseConsumer == null) {
            throw new ConfigCollector.StartupValidationException(
                    "Mixin did not pass Hyinit its phase switch through wire(), so Hyinit cannot start it."
                            + " The bundled Mixin version is not supported. Update Hyinit.");
        }
        phaseConsumer.accept(phase);
    }

    @Override
    public IClassProvider getClassProvider() {
        return this;
    }

    @Override
    public IClassBytecodeProvider getBytecodeProvider() {
        return this;
    }

    @Override
    public ITransformerProvider getTransformerProvider() {
        return this;
    }

    @Override
    public IClassTracker getClassTracker() {
        return this;
    }

    @Override
    public IMixinAuditTrail getAuditTrail() {
        return null;
    }

    @Override
    public IFeatureValidator getFeatureValidator() {
        return IFeatureValidator.ALLOW_ALL;
    }

    @Override
    public IAdviceProvider getAdviceProvider() {
        return (requiredCompatibility, requiredCompatibilityString) -> "Set \"" + MixinCompatibility.MANIFEST_KEY
                + "\": \"" + MixinCompatibility.format(requiredCompatibility) + "\" in the plugin's manifest.json";
    }

    @Override
    public Collection<String> getPlatformAgents() {
        return List.of(MixinPlatformAgentDefault.class.getName(), HyinitPlatformAgent.class.getName());
    }

    @Override
    public IContainerHandle getPrimaryContainer() {
        return new ContainerHandleURI(UrlUtil.LOADER_CODE_SOURCE.toUri());
    }

    @Override
    public Collection<IContainerHandle> getMixinContainers() {
        return Collections.emptyList();
    }

    @Override
    public InputStream getResourceAsStream(String name) {
        byte[] config = configContents.get(name);
        if (config != null) {
            return new ByteArrayInputStream(config);
        }
        ClassLoader own = HyinitMixinService.class.getClassLoader();
        if (name.startsWith("_hyinit.")) {
            return own.getResourceAsStream(name);
        }
        InputStream resource = gameClassLoader.getResourceAsStream(name);
        return resource != null ? resource : own.getResourceAsStream(name);
    }

    public void registerInvalidClass(String className) {}

    @Override
    public boolean isClassLoaded(String className) {
        return gameClassLoader.isClassLoaded(className);
    }

    @Override
    public String getClassRestrictions(String className) {
        return "";
    }

    @Override
    public Collection<ITransformer> getTransformers() {
        return Collections.emptyList();
    }

    @Override
    public Collection<ITransformer> getDelegatedTransformers() {
        return Collections.emptyList();
    }

    @Override
    public void addTransformerExclusion(String name) {}

    @Override
    public MixinEnvironment.CompatibilityLevel getMinCompatibilityLevel() {
        return MixinEnvironment.CompatibilityLevel.JAVA_21;
    }

    @Override
    public MixinEnvironment.CompatibilityLevel getMaxCompatibilityLevel() {
        return MixinEnvironment.CompatibilityLevel.JAVA_25;
    }

    @Override
    public ILogger getLogger(String name) {
        return MixinProblemLogger.get();
    }
}
