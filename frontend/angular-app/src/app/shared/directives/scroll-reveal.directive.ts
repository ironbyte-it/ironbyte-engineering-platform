import { Directive, ElementRef, Input, Renderer2, afterNextRender, DestroyRef, inject } from '@angular/core';

@Directive({
  selector: '[appScrollReveal]',
  standalone: true
})
export class ScrollRevealDirective {
  @Input() delay = '0s';
  
  private el = inject(ElementRef);
  private renderer = inject(Renderer2);
  private destroyRef = inject(DestroyRef);

  constructor() {
    // afterNextRender s'exécute UNIQUEMENT dans le navigateur
    afterNextRender(() => {
      if (typeof IntersectionObserver === 'undefined') {
        this.renderer.setStyle(this.el.nativeElement, 'opacity', '1');
        this.renderer.setStyle(this.el.nativeElement, 'transform', 'translateY(0)');
        return;
      }

      // On prépare l'élément
      this.renderer.setStyle(this.el.nativeElement, 'opacity', '0');
      this.renderer.setStyle(this.el.nativeElement, 'transform', 'translateY(50px)');
      this.renderer.setStyle(this.el.nativeElement, 'transition', `all 0.8s cubic-bezier(0.25, 1, 0.5, 1) ${this.delay}`);

      const observer = new IntersectionObserver((entries) => {
        entries.forEach(entry => {
          if (entry.isIntersecting) {
            this.renderer.setStyle(this.el.nativeElement, 'opacity', '1');
            this.renderer.setStyle(this.el.nativeElement, 'transform', 'translateY(0)');
            observer.unobserve(this.el.nativeElement);
          }
        });
      }, { threshold: 0.1 });

      observer.observe(this.el.nativeElement);

      // Nettoyage automatique
      this.destroyRef.onDestroy(() => observer.disconnect());
    });
  }
}