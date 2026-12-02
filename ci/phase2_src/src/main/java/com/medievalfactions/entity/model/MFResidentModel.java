package com.medievalfactions.entity.model;

import com.medievalfactions.MedievalFactions;
import com.medievalfactions.domain.MFRaceGeneticsExtension;
import com.medievalfactions.entity.MFResidentEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.animation.AnimationState;

/** Guard rig with deterministic inherited stature/build scaling for each resident. */
public final class MFResidentModel extends GeoModel<MFResidentEntity> {
    @Override public ResourceLocation getModelResource(MFResidentEntity animatable) {
        return ResourceLocation.fromNamespaceAndPath(MedievalFactions.MOD_ID, "geo/entities/guard.geo.json");
    }
    @Override public ResourceLocation getTextureResource(MFResidentEntity animatable) {
        return ResourceLocation.fromNamespaceAndPath(MedievalFactions.MOD_ID, "textures/entity/guard.png");
    }
    @Override public ResourceLocation getAnimationResource(MFResidentEntity animatable) {
        return ResourceLocation.fromNamespaceAndPath(MedievalFactions.MOD_ID, "animations/entities/guard_full.animation.json");
    }

    @Override public void setCustomAnimations(MFResidentEntity resident, long instanceId,
                                               AnimationState<MFResidentEntity> animationState) {
        super.setCustomAnimations(resident, instanceId, animationState);
        var phenotype = resident.phenotypeSnapshot().orElse(null);
        var scale = phenotype == null
                ? new MFRaceGeneticsExtension.ModelScale(1.0F, 1.0F)
                : MFRaceGeneticsExtension.modelScale(phenotype);
        getBone("root").ifPresent(root -> {
            root.setScaleX(scale.width());
            root.setScaleY(scale.height());
            root.setScaleZ(scale.width());
        });
    }
}
