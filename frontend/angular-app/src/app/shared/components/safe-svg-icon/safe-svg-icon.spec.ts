import { ComponentFixture, TestBed } from '@angular/core/testing';
import { SafeSvgIconComponent } from './safe-svg-icon';

describe('SafeSvgIconComponent', () => {
  let component: SafeSvgIconComponent;
  let fixture: ComponentFixture<SafeSvgIconComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [SafeSvgIconComponent]
    }).compileComponents();

    fixture = TestBed.createComponent(SafeSvgIconComponent);
    component = fixture.componentInstance;
  });

  it('renders safe SVG geometric elements without innerHTML', () => {
    component.svg =
      '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><circle cx="12" cy="12" r="5"></circle></svg>';
    component.ngOnChanges();
    fixture.detectChanges();

    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('svg circle')).toBeTruthy();
    expect(el.querySelector('script')).toBeNull();
  });

  it('renders fallback icon and strips unsafe SVG payloads', () => {
    component.svg = '<svg viewBox="0 0 24 24"><script>window.__xss=true</script><path d="M0 0" onload="alert(1)"/></svg>';
    component.ngOnChanges();
    fixture.detectChanges();

    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('script')).toBeNull();
    expect(el.innerHTML).not.toContain('onload');
    expect(el.innerHTML).not.toContain('__xss');
    expect(el.querySelector('svg circle')).toBeTruthy(); // fallback icon
  });
});
