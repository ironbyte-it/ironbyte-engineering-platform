import { Component, Input, OnChanges } from '@angular/core';
import { CommonModule } from '@angular/common';
import { SafeSvgModel, parseSafeSvg } from '../../../core/utils/svg-security';

@Component({
  selector: 'app-safe-svg-icon',
  standalone: true,
  imports: [CommonModule],
  template: `
    @if (model; as svgModel) {
      <svg
        xmlns="http://www.w3.org/2000/svg"
        [attr.viewBox]="svgModel.viewBox"
        [attr.width]="fillContainer ? '100%' : svgModel.width"
        [attr.height]="fillContainer ? '100%' : svgModel.height"
        [attr.fill]="svgModel.fill"
        [attr.stroke]="svgModel.stroke"
        [attr.stroke-width]="svgModel.strokeWidth"
        [attr.stroke-linecap]="svgModel.strokeLinecap"
        [attr.stroke-linejoin]="svgModel.strokeLinejoin"
        [attr.preserveAspectRatio]="svgModel.preserveAspectRatio"
        aria-hidden="true"
      >
        @for (el of svgModel.elements; track $index) {
          @switch (el.tag) {
            @case ('path') {
              <svg:path
                [attr.d]="el.attrs['d']"
                [attr.fill]="el.attrs['fill']"
                [attr.stroke]="el.attrs['stroke']"
                [attr.stroke-width]="el.attrs['stroke-width']"
                [attr.stroke-linecap]="el.attrs['stroke-linecap']"
                [attr.stroke-linejoin]="el.attrs['stroke-linejoin']"
              />
            }
            @case ('circle') {
              <svg:circle
                [attr.cx]="el.attrs['cx']"
                [attr.cy]="el.attrs['cy']"
                [attr.r]="el.attrs['r']"
                [attr.fill]="el.attrs['fill']"
                [attr.stroke]="el.attrs['stroke']"
                [attr.stroke-width]="el.attrs['stroke-width']"
              />
            }
            @case ('rect') {
              <svg:rect
                [attr.x]="el.attrs['x']"
                [attr.y]="el.attrs['y']"
                [attr.width]="el.attrs['width']"
                [attr.height]="el.attrs['height']"
                [attr.rx]="el.attrs['rx']"
                [attr.ry]="el.attrs['ry']"
                [attr.fill]="el.attrs['fill']"
                [attr.stroke]="el.attrs['stroke']"
                [attr.stroke-width]="el.attrs['stroke-width']"
              />
            }
            @case ('line') {
              <svg:line
                [attr.x1]="el.attrs['x1']"
                [attr.y1]="el.attrs['y1']"
                [attr.x2]="el.attrs['x2']"
                [attr.y2]="el.attrs['y2']"
                [attr.stroke]="el.attrs['stroke']"
                [attr.stroke-width]="el.attrs['stroke-width']"
                [attr.stroke-linecap]="el.attrs['stroke-linecap']"
              />
            }
            @case ('polyline') {
              <svg:polyline
                [attr.points]="el.attrs['points']"
                [attr.fill]="el.attrs['fill']"
                [attr.stroke]="el.attrs['stroke']"
                [attr.stroke-width]="el.attrs['stroke-width']"
                [attr.stroke-linecap]="el.attrs['stroke-linecap']"
                [attr.stroke-linejoin]="el.attrs['stroke-linejoin']"
              />
            }
            @case ('polygon') {
              <svg:polygon
                [attr.points]="el.attrs['points']"
                [attr.fill]="el.attrs['fill']"
                [attr.stroke]="el.attrs['stroke']"
                [attr.stroke-width]="el.attrs['stroke-width']"
                [attr.stroke-linecap]="el.attrs['stroke-linecap']"
                [attr.stroke-linejoin]="el.attrs['stroke-linejoin']"
              />
            }
            @case ('ellipse') {
              <svg:ellipse
                [attr.cx]="el.attrs['cx']"
                [attr.cy]="el.attrs['cy']"
                [attr.rx]="el.attrs['rx']"
                [attr.ry]="el.attrs['ry']"
                [attr.fill]="el.attrs['fill']"
                [attr.stroke]="el.attrs['stroke']"
                [attr.stroke-width]="el.attrs['stroke-width']"
              />
            }
          }
        }
      </svg>
    } @else {
      <!-- Safe fallback icon if SVG input is invalid or unsafe -->
      <svg
        xmlns="http://www.w3.org/2000/svg"
        viewBox="0 0 24 24"
        [attr.width]="fillContainer ? '100%' : '24'"
        [attr.height]="fillContainer ? '100%' : '24'"
        fill="none"
        stroke="currentColor"
        stroke-width="2"
        stroke-linecap="round"
        stroke-linejoin="round"
        aria-hidden="true"
      >
        <svg:circle cx="12" cy="12" r="10" />
        <svg:line x1="12" y1="8" x2="12" y2="12" />
        <svg:line x1="12" y1="16" x2="12.01" y2="16" />
      </svg>
    }
  `,
  styles: [
    `
      :host {
        display: inline-flex;
        align-items: center;
        justify-content: center;
      }
      svg {
        display: block;
      }
    `
  ]
})
export class SafeSvgIconComponent implements OnChanges {
  @Input() svg: string | null | undefined = '';
  @Input() fillContainer = false;

  model: SafeSvgModel | null = null;

  ngOnChanges(): void {
    this.model = parseSafeSvg(this.svg);
  }
}
