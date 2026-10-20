/*
 * Copyright (C) 2026 Loxy OS
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License
 */

package com.android.dialer.animation;

import android.annotation.SuppressLint;
import android.view.MotionEvent;
import android.view.View;
import androidx.annotation.Nullable;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import com.android.dialer.theme.common.R;

/**
 * Spring motion for Loxy's Dialer: every movement settles with a spring (constitution Madde 24:
 * damping 0.85, stiffness 900) instead of a fixed duration curve. Built on AndroidX
 * DynamicAnimation.
 */
public final class LoxySpring {

  /** Baseline spring of the Loxy motion matrix. */
  public static final float DAMPING = 0.85f;

  public static final float STIFFNESS = 900f;

  /** Softer spring for large travel (sheets, toolbars). */
  public static final float STIFFNESS_LOW = 500f;

  /** Scale a pressed control settles at (One UI style press feedback). */
  private static final float PRESSED_SCALE = 0.92f;

  private LoxySpring() {}

  public static SpringForce force(float finalPosition, float stiffness) {
    return new SpringForce(finalPosition).setDampingRatio(DAMPING).setStiffness(stiffness);
  }

  /** One running spring per view property, with the end action of the latest request. */
  private static final class Holder {
    final SpringAnimation spring;
    @Nullable Runnable onEnd;

    Holder(View view, DynamicAnimation.ViewProperty property) {
      spring = new SpringAnimation(view, property);
      spring.addEndListener(
          (animation, canceled, value, velocity) -> {
            Runnable action = onEnd;
            onEnd = null;
            if (!canceled && action != null) {
              action.run();
            }
          });
    }
  }

  /** Springs {@code property} of {@code view} to {@code target}; jumps when not animating. */
  public static void animate(
      View view,
      DynamicAnimation.ViewProperty property,
      float target,
      float stiffness,
      boolean animate,
      @Nullable Runnable onEnd) {
    int key = keyFor(property);
    Object tag = view.getTag(key);
    Holder holder;
    if (tag instanceof Holder) {
      holder = (Holder) tag;
    } else {
      holder = new Holder(view, property);
      view.setTag(key, holder);
    }
    if (!animate) {
      holder.onEnd = null;
      holder.spring.cancel();
      property.setValue(view, target);
      if (onEnd != null) {
        onEnd.run();
      }
      return;
    }
    holder.onEnd = onEnd;
    holder.spring.setSpring(force(target, stiffness));
    holder.spring.start();
  }

  /** Spring translationY (toolbars, sheets). */
  public static void translateY(View view, float target, boolean animate) {
    animate(view, DynamicAnimation.TRANSLATION_Y, target, STIFFNESS_LOW, animate, null);
  }

  /** Spring fade in; the view becomes visible first. */
  public static void fadeIn(View view, boolean animate) {
    if (view.getVisibility() != View.VISIBLE) {
      view.setAlpha(0f);
      view.setVisibility(View.VISIBLE);
    }
    animate(view, DynamicAnimation.ALPHA, 1f, STIFFNESS, animate, null);
  }

  /** Spring fade out; the view is GONE once the spring settles. */
  public static void fadeOut(View view, boolean animate) {
    animate(
        view,
        DynamicAnimation.ALPHA,
        0f,
        STIFFNESS,
        animate,
        () -> view.setVisibility(View.GONE));
  }

  /**
   * Adds One UI style press feedback: the control sinks slightly while pressed and springs back
   * on release. Does not consume touches.
   */
  @SuppressLint("ClickableViewAccessibility")
  public static void attachPressFeedback(View view) {
    view.setOnTouchListener(
        (v, event) -> {
          switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
              scaleTo(v, PRESSED_SCALE);
              break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
              scaleTo(v, 1f);
              break;
            default:
              break;
          }
          return false;
        });
  }

  /** Springs the view's scale (both axes) to {@code scale}. */
  public static void scaleTo(View view, float scale) {
    animate(view, DynamicAnimation.SCALE_X, scale, STIFFNESS, true, null);
    animate(view, DynamicAnimation.SCALE_Y, scale, STIFFNESS, true, null);
  }

  private static int keyFor(DynamicAnimation.ViewProperty property) {
    if (property == DynamicAnimation.ALPHA) {
      return R.id.loxy_spring_alpha;
    } else if (property == DynamicAnimation.TRANSLATION_Y) {
      return R.id.loxy_spring_translation_y;
    } else if (property == DynamicAnimation.SCALE_X) {
      return R.id.loxy_spring_scale_x;
    } else if (property == DynamicAnimation.SCALE_Y) {
      return R.id.loxy_spring_scale_y;
    }
    return R.id.loxy_spring_other;
  }
}
