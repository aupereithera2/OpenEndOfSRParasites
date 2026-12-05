package transcen.boot;

import cpw.mods.modlauncher.api.IEnvironment;
import cpw.mods.modlauncher.api.ITransformationService;
import cpw.mods.modlauncher.api.ITransformer;
import java.util.Collections;
import java.util.List;
import java.util.ServiceLoader;
import java.util.Set;
import net.minecraftforge.fml.loading.FMLConfig;
import net.minecraftforge.fml.loading.ImmediateWindowProvider;

public final class RestartContinuation implements ITransformationService {
    public RestartContinuation() {
        ReinforcedBoot.install();
    }

    @Override public String name() { return "transcen-startup-continuation"; }
    @Override public void onLoad(IEnvironment environment, Set<String> services) { }
    @Override public List<ITransformer> transformers() { return Collections.emptyList(); }

    @Override public void initialize(IEnvironment environment) {
        if (!"forgeclient".equals(environment.getProperty(IEnvironment.Keys.LAUNCHTARGET.get()).orElse(null))) return;
        try {
            if(ReleaseConfiguration.decryptOnly()){
                ReinforcedBoot.ensureProvider();return;
            }
            if (FMLConfig.getBoolConfigValue(FMLConfig.ConfigValue.EARLY_WINDOW_CONTROL)) {
                ReinforcedBoot.ensureProvider();
                return;
            }
            boolean verifiedRestart = ReinforcedBoot.isVerifiedRestart();
            if (verifiedRestart) initializeOtherProviders();
            ReinforcedBoot.enterControlledWindow();
            if (!verifiedRestart) initializeOtherProviders();
            ReinforcedBoot.resumeProvider();
        } catch (Exception error) {
            throw new IllegalStateException("Could not finish Transcen bootstrap", error);
        }
    }

    private void initializeOtherProviders() {
        Module own = getClass().getModule();
        ServiceLoader.load(own.getLayer(), ImmediateWindowProvider.class).stream()
                .filter(provider -> provider.type().getModule().getLayer() == own.getLayer())
                .filter(provider -> provider.type().getModule() != own)
                .forEach(provider -> provider.get().name());
    }
}
