import {
  Component,
  ElementRef,
  ViewChild,
  AfterViewInit,
  OnDestroy,
  Inject,
  PLATFORM_ID
} from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import type * as ThreeTypes from 'three';

@Component({
  selector: 'app-particles-bg',
  standalone: true,
  template: `<div #canvasContainer class="canvas-stars"></div>`,
  styles: [`
    .canvas-stars {
      position: fixed;
      top: 0;
      left: 0;
      width: 100vw;
      height: 100vh;
      z-index: -1;
      pointer-events: none;
    }
  `]
})
export class ParticlesBgComponent implements AfterViewInit, OnDestroy {
  @ViewChild('canvasContainer', { static: true }) canvasContainer!: ElementRef<HTMLDivElement>;
  private animationId?: number;
  private renderer?: ThreeTypes.WebGLRenderer;
  private scene?: ThreeTypes.Scene;
  private camera?: ThreeTypes.PerspectiveCamera;
  private destroyed = false;
  private resizeHandler?: () => void;

  constructor(@Inject(PLATFORM_ID) private platformId: Object) {}

  ngAfterViewInit(): void {
    if (!isPlatformBrowser(this.platformId)) {
      return;
    }

    const prefersReducedMotion =
      typeof window.matchMedia === 'function' &&
      window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    if (prefersReducedMotion) {
      return;
    }

    void this.initStarsBackground();
  }

  ngOnDestroy(): void {
    this.destroyed = true;
    if (!isPlatformBrowser(this.platformId)) {
      return;
    }
    if (this.animationId !== undefined) {
      cancelAnimationFrame(this.animationId);
    }
    if (this.resizeHandler) {
      window.removeEventListener('resize', this.resizeHandler);
    }
    this.renderer?.dispose();
  }

  private async initStarsBackground(): Promise<void> {
    try {
      const THREE = await import('three');
      if (this.destroyed) {
        return;
      }

      const container = this.canvasContainer.nativeElement;
      const width = window.innerWidth;
      const height = window.innerHeight;

      this.scene = new THREE.Scene();
      this.camera = new THREE.PerspectiveCamera(75, width / height, 0.1, 1000);
      this.camera.position.z = 5;

      this.renderer = new THREE.WebGLRenderer({ alpha: true, antialias: true });
      this.renderer.setSize(width, height);
      this.renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
      container.appendChild(this.renderer.domElement);

      const geometry = new THREE.BufferGeometry();
      const particleCount = 1000;
      const posArray = new Float32Array(particleCount * 3);

      for (let i = 0; i < particleCount * 3; i++) {
        posArray[i] = (Math.random() - 0.5) * 25;
      }

      geometry.setAttribute('position', new THREE.BufferAttribute(posArray, 3));
      const material = new THREE.PointsMaterial({
        size: 0.03,
        color: 0x06b6d4,
        transparent: true,
        opacity: 0.6
      });

      const particlesMesh = new THREE.Points(geometry, material);
      this.scene.add(particlesMesh);

      const animate = () => {
        if (this.destroyed || !this.renderer || !this.scene || !this.camera) {
          return;
        }
        this.animationId = requestAnimationFrame(animate);
        particlesMesh.rotation.y += 0.0005;
        particlesMesh.rotation.x += 0.0002;
        this.renderer.render(this.scene, this.camera);
      };
      animate();

      this.resizeHandler = () => {
        if (!this.camera || !this.renderer) {
          return;
        }
        const w = window.innerWidth;
        const h = window.innerHeight;
        this.camera.aspect = w / h;
        this.camera.updateProjectionMatrix();
        this.renderer.setSize(w, h);
      };
      window.addEventListener('resize', this.resizeHandler);
    } catch {
      // WebGL may be unavailable in headless or test environments.
    }
  }
}
