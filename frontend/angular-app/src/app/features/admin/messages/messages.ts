import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { ContactService } from '../../../data-access/contact.service';
import { ContactMessage } from '../../../models/contact-message.model';

@Component({
  selector: 'app-messages',
  standalone: true,
  imports: [CommonModule, TranslatePipe],
  templateUrl: './messages.html',
  styleUrl: './messages.scss'
})
export class MessagesComponent implements OnInit {
  messages: ContactMessage[] = [];
  selectedMessage: ContactMessage | null = null;

  constructor(
    private contactService: ContactService,
    private translate: TranslateService
  ) {}

  ngOnInit() {
    this.loadMessages();
  }

  loadMessages() {
    this.contactService.getMessages().subscribe(data => {
      // Trier par date (les plus récents en haut)
      this.messages = [...data].sort((a, b) => b.sentAt.getTime() - a.sentAt.getTime());
    });
  }

  selectMessage(msg: ContactMessage) {
    this.selectedMessage = msg;
    if (!msg.isRead) {
      this.contactService.markAsRead(msg.id).subscribe({
        next: () => {
          msg.isRead = true;
        },
        error: () => {}
      });
    }
  }

  deleteMessage(id: number, event: Event) {
    event.stopPropagation(); // Empêche de sélectionner le message en cliquant sur supprimer
    if (confirm(this.translate.instant('ADMIN_MESSAGES.CONFIRM_DELETE'))) {
      this.contactService.deleteMessage(id).subscribe({
        next: () => {
          this.loadMessages();
          if (this.selectedMessage?.id === id) {
            this.selectedMessage = null;
          }
        },
        error: () => {}
      });
    }
  }
}