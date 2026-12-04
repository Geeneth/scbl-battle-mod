package scbl.bridge;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ScblBridge implements ModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("scbl");

    @Override
    public void onInitialize() {
        // scripts/smoke-match.sh waits for this exact line
        LOG.info("[scbl] bridge loaded");
    }
}
