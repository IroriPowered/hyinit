package cc.irori.hyinit.mixin.impl;

import cc.irori.hyinit.HyinitLogger;
import cc.irori.hyinit.shared.SourceMetaStore;
import cc.irori.hyinit.shared.SourceMetadata;
import cc.irori.hyinit.util.LoaderUtil;
import cc.irori.hyinit.util.UrlConversionException;
import cc.irori.hyinit.util.UrlUtil;
import com.hypixel.hytale.common.plugin.PluginIdentifier;
import com.hypixel.hytale.server.core.plugin.PluginClassLoader;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.io.UncheckedIOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PluginClassLoader.class)
public class MixinPluginClassLoader extends URLClassLoader {

    public MixinPluginClassLoader(URL[] urls, ClassLoader parent) {
        super(urls, parent);
    }

    @Unique
    private static final String hyinit$BUILTIN_LOADER_NAME = "BuiltinPlugin";

    @Unique
    private static final String hyinit$SERVICES = "META-INF/services/";

    @ModifyArg(
            method =
                    "<init>(Lcom/hypixel/hytale/server/core/plugin/PluginManager;Lcom/hypixel/hytale/common/plugin/PluginIdentifier;ZZ[Ljava/net/URL;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Ljava/net/URLClassLoader;<init>(Ljava/lang/String;[Ljava/net/URL;Ljava/lang/ClassLoader;)V"),
            index = 0)
    private static String hyinit$nameEarlyPluginLoader(String name, URL[] urls, ClassLoader parent) {
        if (urls.length == 0 || !name.startsWith(hyinit$BUILTIN_LOADER_NAME)) return name;
        for (URL url : urls) {
            if (!hyinit$isEarlyPluginSource(url)) return name;
        }
        return PluginIdentifier.THIRD_PARTY_LOADER_NAME + name.substring(hyinit$BUILTIN_LOADER_NAME.length());
    }

    @Unique
    private static boolean hyinit$isEarlyPluginSource(URL url) {
        try {
            SourceMetadata metadata = SourceMetaStore.get(LoaderUtil.normalizeExistingPath(UrlUtil.asPath(url)));
            return metadata != null && metadata.isEarlyPlugin();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    @Inject(method = "loadLocalClass", at = @At("HEAD"), cancellable = true)
    private void hyinit$guardNullClassName(String name, CallbackInfoReturnable<Class<?>> cir) {
        if (name == null) {
            HyinitLogger.get().warn("Skipping loadLocalClass with null class name");
            cir.setReturnValue(null);
        }
    }

    // OrbisGuard compatibility:
    // When the same class is present in both the earlyplugin jar and the mod jar, prioritize the mod's.
    // To do this, we need to check the SourceMetadata of the loaded class.
    @WrapOperation(
            method = "loadClass0",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Ljava/lang/ClassLoader;loadClass(Ljava/lang/String;)Ljava/lang/Class;"),
            require = 1)
    private Class<?> hyinit$resolveParentClass(ClassLoader parent, String name, Operation<Class<?>> original)
            throws ClassNotFoundException {
        Class<?> parentClass = original.call(parent, name);
        SourceMetadata source = SourceMetaStore.metadataOf(parentClass);
        if (source == null || !source.isEarlyPlugin()) return parentClass;
        if (super.findResource(LoaderUtil.getClassFileName(name)) != null) {
            try {
                return super.loadClass(name, false);
            } catch (ClassNotFoundException ignored) {
                return parentClass;
            }
        }
        if (source.hasMainClass() && !source.sharesClass(name)) {
            throw new ClassNotFoundException(name);
        }
        return parentClass;
    }

    @Inject(method = "loadClass0", at = @At("HEAD"), cancellable = true)
    private void hyinit$routeSharedPackageToHyinit(
            String name, boolean useBridge, CallbackInfoReturnable<Class<?>> cir) {
        if (name == null) return;
        ClassLoader owner = PluginClassLoader.class.getClassLoader();
        String fileName = LoaderUtil.getClassFileName(name);
        URL early = owner.getResource(fileName);
        if (early == null) return;
        if (!hyinit$isSharedPackage(name, fileName, early)) return;
        try {
            Class<?> hyinitClass = owner.loadClass(name);
            if (hyinitClass != null) {
                cir.setReturnValue(hyinitClass);
            }
        } catch (ClassNotFoundException ignored) {
        }
    }

    @Unique
    private boolean hyinit$isSharedPackage(String name, String fileName, URL early) {
        URL local = super.findResource(fileName);
        if (local == null) return false;
        try {
            Path localSource = LoaderUtil.normalizeExistingPath(UrlUtil.getCodeSource(local, fileName));
            Path earlySource = LoaderUtil.normalizeExistingPath(UrlUtil.getCodeSource(early, fileName));
            if (!localSource.equals(earlySource)) return false;
            SourceMetadata metadata = SourceMetaStore.get(earlySource);
            return metadata != null && metadata.declaresSharedPackages() && metadata.sharesClass(name);
        } catch (UrlConversionException | UncheckedIOException | IllegalArgumentException ignored) {
            return false;
        }
    }

    // Certain plugins may attempt to use getResource to read its manifest file (why),
    // this causes a conflict with HyinitClassLoader that includes manifests of early plugins.

    // Might need a better fix some day...
    @WrapOperation(
            method = "getResource",
            at = @At(value = "INVOKE", target = "Ljava/lang/ClassLoader;getResource(Ljava/lang/String;)Ljava/net/URL;"))
    private URL hyinit$blockLoadingManifestResource(ClassLoader instance, String name, Operation<URL> original) {
        if (name.equalsIgnoreCase("manifest.json")) {
            return null;
        }
        URL resource = original.call(instance, name);
        if (resource == null) return null;
        URL local = super.findResource(name);
        return local != null && hyinit$earlyPluginMetadata(resource, name) != null ? local : resource;
    }

    @WrapOperation(
            method = "getResources",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Ljava/lang/ClassLoader;getResources(Ljava/lang/String;)Ljava/util/Enumeration;"))
    private Enumeration<URL> hyinit$blockLoadingManifestResources(
            ClassLoader instance,
            String name,
            Operation<Enumeration<URL>> original,
            @Share("earlyResources") LocalRef<List<URL>> earlyResources) {
        if (name.equalsIgnoreCase("manifest.json")) {
            return Collections.emptyEnumeration();
        }
        boolean ownService = hyinit$isOwnService(name);
        List<URL> server = new ArrayList<>();
        List<URL> early = new ArrayList<>();
        Enumeration<URL> resources = original.call(instance, name);
        while (resources.hasMoreElements()) {
            URL resource = resources.nextElement();
            SourceMetadata metadata = hyinit$earlyPluginMetadata(resource, name);
            if (metadata == null) {
                server.add(resource);
            } else if (!ownService && (!metadata.hasMainClass() || metadata.sharesClass(name.replace('/', '.')))) {
                early.add(resource);
            }
        }
        earlyResources.set(early);
        return Collections.enumeration(server);
    }

    @Inject(
            method = "getResources",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/hypixel/hytale/server/core/plugin/PluginManager;getBridgeClassLoader()Lcom/hypixel/hytale/server/core/plugin/PluginManager$PluginBridgeClassLoader;"),
            require = 1)
    private void hyinit$addEarlyPluginResources(
            String name,
            CallbackInfoReturnable<Enumeration<URL>> cir,
            @Local ObjectArrayList<URL> results,
            @Share("earlyResources") LocalRef<List<URL>> earlyResources) {
        List<URL> early = earlyResources.get();
        if (early != null) results.addAll(early);
    }

    @Unique
    private boolean hyinit$isOwnService(String name) {
        if (!name.startsWith(hyinit$SERVICES)) return false;
        String service = name.substring(hyinit$SERVICES.length());
        if (super.findResource(LoaderUtil.getClassFileName(service)) == null) return false;
        try {
            return loadClass(service).getClassLoader() == (Object) this;
        } catch (ClassNotFoundException | LinkageError ignored) {
            return false;
        }
    }

    @Unique
    private static SourceMetadata hyinit$earlyPluginMetadata(URL resource, String name) {
        try {
            SourceMetadata metadata =
                    SourceMetaStore.get(LoaderUtil.normalizeExistingPath(UrlUtil.getCodeSource(resource, name)));
            return metadata != null && metadata.isEarlyPlugin() ? metadata : null;
        } catch (UrlConversionException | RuntimeException ignored) {
            return null;
        }
    }
}
