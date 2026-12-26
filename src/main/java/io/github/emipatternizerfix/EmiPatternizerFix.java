package io.github.emipatternizerfix;

import com.mojang.logging.LogUtils;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

@Mod(value = EmiPatternizerFix.MODID, dist = Dist.CLIENT)
public class EmiPatternizerFix {
    public static final String MODID = "emi_patternizer_fix";
    public static final Logger LOGGER = LogUtils.getLogger();

    public EmiPatternizerFix() {
        LOGGER.info("EMI Patternizer Fix initialized (top-down ordering, RS2 close protection, failure abort & deferred cache, overflow drop)");
    }
}
